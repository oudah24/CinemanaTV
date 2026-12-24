package com.cinematv.app.data.repo

import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Each account's own things ([AccountData]) in a file of its own, and the guest's (this TV signed out): the owner on
 * show ([owner]: the one signed in, else the guest) kept in memory for every screen ([data]). Another account's file
 * is read only when something of theirs must change (a save that started before they signed out).
 *
 * Until 1.64 these lived in the settings file, one pool for the whole TV, rewritten whole at every save of the
 * player's place (every 10 seconds); a damaged file lost everything in it, settings and sign-in too.
 */
class AccountStore(private val dir: File?) {
    private val gson = Gson()
    private val editLock = Mutex()
    private val writeLock = Mutex()
    private val memory = HashMap<String, AccountData>()                 // (guarded by editLock)
    private val dirty = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private val _owner = MutableStateFlow<String?>(null)
    private val _data = MutableStateFlow<AccountData?>(null)

    /** Whose things are on show: the account signed in, or the guest (null until the first is read). */
    val owner: StateFlow<String?> = _owner

    /** The things of [owner] (null until read). */
    val data: StateFlow<AccountData?> = _data

    private val _version = MutableStateFlow(0L)

    /** Moves on with every change to anyone's things (for what reads another owner's: the guest's from before 1.64). */
    val version: StateFlow<Long> = _version

    /**
     * A part of the things on show ([pick]: the places, the play log…), as they are at every moment: read the moment
     * after another account signs in, it's already that account's. (Until this was made, each part was handed on by a
     * coroutine of its own, a moment behind: a list made right after a switch could take the account before's.)
     */
    fun <T> view(pick: (AccountData) -> T): Flow<T> = data.filterNotNull().map(pick).distinctUntilChanged()

    /** Puts [owner]'s things on show (read from their file the first time). */
    suspend fun show(owner: String) {
        editLock.withLock {
            val d = memory[owner] ?: load(owner).also { memory[owner] = it }
            _owner.value = owner
            _data.value = d
        }
    }

    /** [owner]'s things as they are now. */
    suspend fun read(owner: String): AccountData = editLock.withLock { memory[owner] ?: load(owner).also { memory[owner] = it } }

    /**
     * Changes [owner]'s things (theirs only, whoever is on show now): kept in memory at once, written to their file
     * right after. The guest's things from before 1.64 that change become the guest's own ([Unclaimed]).
     *
     * A change is made and written whole even if what asked for it is closed meanwhile (a page left at once): the TV
     * never shows a change its file doesn't have.
     */
    suspend fun edit(owner: String, transform: (AccountData) -> AccountData): AccountData = withContext(NonCancellable) {
        var changed = false
        val next = editLock.withLock {
            val cur = memory[owner] ?: load(owner)
            var n = transform(cur).pruned()
            if (n.unclaimed != null && n.unclaimed == cur.unclaimed) n = settleUnclaimed(cur, n)
            if (n == cur) {
                memory[owner] = cur
                cur
            } else {
                memory[owner] = n
                if (_owner.value == owner) _data.value = n
                _version.value++
                changed = true
                n
            }
        }
        if (changed) write(owner)
        next
    }

    /** Changes two owners' things together (one before the other is written: a move between them). */
    suspend fun editBoth(a: String, b: String, transform: (AccountData, AccountData) -> Pair<AccountData, AccountData>) = withContext(NonCancellable) {
        editLock.withLock {
            val ca = memory[a] ?: load(a)
            val cb = memory[b] ?: load(b)
            val (na, nb) = transform(ca, cb)
            memory[a] = na.pruned(); memory[b] = nb.pruned()
            if (_owner.value == a) _data.value = memory[a]
            if (_owner.value == b) _data.value = memory[b]
            _version.value++
        }
        write(a); write(b)
    }

    /** Puts [data] in as [owner]'s whole (moving this TV's things from before 1.64; see [Stores]). */
    suspend fun replace(owner: String, data: AccountData) = withContext(NonCancellable) {
        editLock.withLock {
            memory[owner] = data
            if (_owner.value == owner) _data.value = data
            _version.value++
        }
        write(owner)
    }

    // ------------------------------------------------------------------ files

    private class Saved(val v: Int = 1, val owner: String = "", val data: AccountData? = null)

    private fun fileOf(owner: String): File? = dir?.let { File(it, fileName(owner)) }

    /**
     * [owner]'s file, read and understood once, away from the screen's thread (signing in or out, and Settings →
     * Account, read a file the first time: until this was made, on the screen's thread, and each file twice).
     */
    private suspend fun load(owner: String): AccountData = withContext(Dispatchers.IO) {
        val f = fileOf(owner) ?: return@withContext AccountData()
        var found: AccountData? = null
        SafeFile(f).read { text -> parse(text, owner)?.also { found = it } != null }
        found ?: AccountData()
    }

    private fun parse(text: String, owner: String): AccountData? = runCatching {
        val s = gson.fromJson(text, Saved::class.java)
        s?.data?.takeIf { s.owner == owner }?.sane()
    }.getOrNull()

    /** Writes [owner]'s things (once for several changes made meanwhile). */
    private suspend fun write(owner: String) {
        dirty.add(owner)
        withContext(Dispatchers.IO) {
            writeLock.withLock {
                if (!dirty.remove(owner)) return@withLock
                val d = editLock.withLock { memory[owner] } ?: return@withLock
                val f = fileOf(owner) ?: return@withLock
                val ok = runCatching { SafeFile(f).write(gson.toJson(Saved(owner = owner, data = d))) }.isSuccess
                if (!ok) dirty.add(owner)          // (tried again with the next change)
            }
        }
    }

    companion object {
        /** The file's name for [owner]: the guest's, or one made from the account's id (any characters it has). */
        fun fileName(owner: String): String =
            if (owner == Owner.GUEST) "guest.json"
            else "u-" + java.security.MessageDigest.getInstance("SHA-256").digest(owner.toByteArray())
                .joinToString("") { "%02x".format(it) }.take(32) + ".json"
    }
}

/**
 * [after] with the guest's things from before 1.64 that changed since [before] no longer counted as unclaimed (the
 * guest made them their own).
 */
internal fun settleUnclaimed(before: AccountData, after: AccountData): AccountData {
    val u = after.unclaimed ?: return after
    fun <V> changed(a: Map<String, V>, b: Map<String, V>): Set<String> = (a.keys + b.keys).filterTo(HashSet()) { a[it] != b[it] }
    return after.copy(
        unclaimed = u.without(
            progress = changed(before.progress, after.progress).intersect(u.progress),
            historyLog = changed(before.historyLog, after.historyLog).intersect(u.historyLog),
            seriesWatch = changed(before.seriesWatch, after.seriesWatch).intersect(u.seriesWatch),
            recentHidden = changed(before.recentHidden, after.recentHidden).intersect(u.recentHidden),
            searchesChanged = before.searches != after.searches,
        ),
    )
}

/** What Gson left out of a file (a part missing from an older or damaged one) as empty, never null. */
@Suppress("SENSELESS_COMPARISON", "USELESS_ELVIS")
internal fun AccountData.sane(): AccountData = copy(
    progress = (progress ?: emptyMap()).filter { (k, v) -> k != null && v != null && v.videoId != null && v.title != null },
    historyLog = (historyLog ?: emptyMap()).filter { (k, v) -> k != null && v != null },
    seriesWatch = (seriesWatch ?: emptyMap()).filter { (k, v) -> k != null && v != null && v.seriesId != null && v.title != null && v.lastEpisodeId != null },
    recentHidden = (recentHidden ?: emptyMap()).filter { (k, v) -> k != null && v != null },
    searches = (searches ?: emptyList()).filter { it != null },
    outbox = (outbox ?: emptyList()).filter { it != null && it.what != null && it.videoId != null && it.list != null && it.user != null },
    unclaimed = unclaimed?.let { u ->
        Unclaimed(
            progress = u.progress ?: emptySet(), historyLog = u.historyLog ?: emptySet(), seriesWatch = u.seriesWatch ?: emptySet(),
            recentHidden = u.recentHidden ?: emptySet(), searches = u.searches ?: emptyList(),
        ).takeUnless { it.isEmpty }
    },
)

/**
 * A file written safely: the new text to a file beside it, flushed to the disk, then moved over the old one (which is
 * kept as ".bak"). A TV switched off at any moment leaves the old or the new copy, never half of one. Reading: the
 * file, else the copy before it; a damaged file is put aside (".bad-…", never deleted) and the copy before it read.
 */
internal class SafeFile(private val file: File) {
    private val bak get() = File(file.path + ".bak")
    private val tmp get() = File(file.path + ".tmp")

    /** The text, the first of the file and its last copy that [valid] accepts; null when neither is there or good. */
    fun read(valid: (String) -> Boolean): String? {
        val main = runCatching { file.takeIf { it.exists() }?.readText() }.getOrNull()
        if (main != null && valid(main)) return main
        if (main != null) runCatching { file.renameTo(File(file.path + ".bad-" + System.currentTimeMillis())) }
        val old = runCatching { bak.takeIf { it.exists() }?.readText() }.getOrNull()
        return old?.takeIf(valid)
    }

    fun write(text: String) {
        file.parentFile?.mkdirs()
        java.io.FileOutputStream(tmp).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.flush()
            runCatching { out.fd.sync() }
        }
        if (file.exists()) {
            bak.delete()
            if (!file.renameTo(bak)) file.copyTo(bak, overwrite = true)
        }
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
    }
}
