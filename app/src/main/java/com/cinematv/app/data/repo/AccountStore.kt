package com.cinematv.app.data.repo

import com.cinematv.app.attempt

import com.google.gson.Gson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Each account's own things ([AccountData]) in a file of its own, and the guest's (this TV signed out): the owner on
 * show ([owner]: the one signed in, else the guest) kept in memory for every screen ([data]). Another account's file
 * is read only when something of theirs must change (a save that started before they signed out).
 *
 * A change shows at once and is written to its owner's file right after (a moment later on the disk: safely, see
 * [SafeFile]). Until it's there, its owner is [unsaved]. A write that fails (the TV's storage full, a fault) is tried
 * again by itself a few times ([retryAfterMs]), with every later change of that owner, and when the app goes to the
 * background ([flush]); if it still can't be written, [trouble] says so once, and the change stays shown (it's lost
 * if the app is closed before it's written). Nothing is retried for ever.
 *
 * Until 1.64 these lived in the settings file, one pool for the whole TV, rewritten whole at every save of the
 * player's place (every 10 seconds); a damaged file lost everything in it, settings and sign-in too.
 */
class AccountStore internal constructor(
    private val dir: File?,
    private val steps: FileSteps = FileSteps.Real,
    private val retryAfterMs: List<Long> = listOf(1_000L, 5_000L, 30_000L),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    constructor(dir: File?) : this(dir, FileSteps.Real)

    private val gson = Gson()
    private val editLock = Mutex()
    private val writeLock = Mutex()
    private val memory = HashMap<String, AccountData>()                 // (guarded by editLock)
    private val changes = HashMap<String, Long>()                       // each owner's changes, counted (editLock)

    private val _owner = MutableStateFlow<String?>(null)
    private val _data = MutableStateFlow<AccountData?>(null)

    /** Whose things are on show: the account signed in, or the guest (null until the first is read). */
    val owner: StateFlow<String?> = _owner

    /** The things of [owner] (null until read). */
    val data: StateFlow<AccountData?> = _data

    private val _version = MutableStateFlow(0L)

    /** Moves on with every change to anyone's things (for what reads another owner's: the guest's from before 1.64). */
    val version: StateFlow<Long> = _version

    private val _unsaved = MutableStateFlow<Set<String>>(emptySet())

    /** The owners whose last change isn't in their file yet (being written, or its write failed). */
    val unsaved: StateFlow<Set<String>> = _unsaved

    private val _trouble = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Once a write has failed and kept failing through every try again ([retryAfterMs]): the screen says so. */
    val trouble: SharedFlow<Unit> = _trouble

    private val retryLock = Any()
    private var retrying = false                                        // (retryLock) since the last time all was saved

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
     * Made and written whole even if what asked for it is closed meanwhile (a page left at once). Whether it reached
     * the file: [unsaved].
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
                putLocked(owner, n)
                changed = true
                n
            }
        }
        if (changed) save(owner)
        next
    }

    /** Puts [data] in as [owner]'s whole. */
    suspend fun replace(owner: String, data: AccountData) = withContext(NonCancellable) {
        editLock.withLock { putLocked(owner, data) }
        save(owner)
    }

    /** (editLock held) [owner]'s things are [d] now: shown if theirs are, and not in their file yet. */
    private fun putLocked(owner: String, d: AccountData) {
        memory[owner] = d
        changes[owner] = (changes[owner] ?: 0L) + 1
        _unsaved.update { it + owner }
        if (_owner.value == owner) _data.value = d
        _version.value++
    }

    // ------------------------------------------------------------------ moving between files

    /**
     * This TV's things from before 1.64, each owner's [parts] added to what they have (what's there already wins:
     * [combineMoved]) and marked taken in ([AccountData.movedIn]) in the same write; an owner who took theirs in
     * already is left as is (a move cut short and done again: what moved on since isn't brought back). True when
     * every one is in its file (the move may be marked done then).
     */
    suspend fun takeIn(parts: Map<String, AccountData>): Boolean = withContext(NonCancellable) {
        for ((owner, part) in parts) edit(owner) { if (it.movedIn) it else combineMoved(it, part).copy(movedIn = true) }
        parts.keys.none { it in _unsaved.value }
    }

    /**
     * The guest's things from before 1.64 ([AccountData.unclaimed]) moved to [to]'s own, in three steps, each in its
     * file before the next: the guest's file says where they're going (from then on no one else is offered them),
     * [to]'s file takes them in, the guest's lets them go. Cut anywhere (the TV switched off, a write failing), nothing
     * is lost and nothing is given twice: the move is finished later ([finishMoves]). Until this was made the two
     * files were written one after the other: a cut between them lost the things, or left them offered again.
     * True: all done.
     */
    suspend fun moveUnclaimed(to: String): Boolean = withContext(NonCancellable) {
        if (Owner.userOf(to) == null) return@withContext false
        val going = read(Owner.GUEST).unclaimed?.movingTo
        if (going != null && going != to) return@withContext false                 // (already on its way to another)
        edit(Owner.GUEST) { g -> g.unclaimed?.takeIf { it.movingTo == null }?.let { u -> g.copy(unclaimed = u.copy(movingTo = to)) } ?: g }
        if (Owner.GUEST in _unsaved.value) return@withContext false
        finishMoves()
    }

    /** Finishes a move of the guest's things from before 1.64 that was cut short (see [moveUnclaimed]). True: none left. */
    suspend fun finishMoves(): Boolean = withContext(NonCancellable) {
        val guest = read(Owner.GUEST)
        val to = guest.unclaimed?.movingTo ?: return@withContext true
        edit(to) { claimUnclaimed(guest, it).first }                                 // (done again, nothing doubles)
        if (to in _unsaved.value) return@withContext false
        edit(Owner.GUEST) { g -> if (g.unclaimed?.movingTo == to) claimUnclaimed(g, AccountData()).second else g }
        Owner.GUEST !in _unsaved.value
    }

    // ------------------------------------------------------------------ writing

    /**
     * Writes every owner's changes that aren't in their file yet, now; then finishes a move cut short. True when
     * everything is in its files. (The app going to the background asks for it: it may be closed there.)
     */
    suspend fun flush(): Boolean = withContext(NonCancellable) {
        for (o in _unsaved.value) save(o)
        _unsaved.value.isEmpty() && finishMoves() && _unsaved.value.isEmpty()
    }

    /**
     * Writes [owner]'s things as they are now, if they aren't in their file yet (one write for several changes made
     * meanwhile). True: their file has them. A failure is tried again by itself ([retryLater]).
     */
    private suspend fun save(owner: String): Boolean {
        val ok = withContext(NonCancellable + Dispatchers.IO) { writeLock.withLock { saveLocked(owner) } }
        if (!ok) retryLater()
        return ok
    }

    /** (writeLock held) see [save]. */
    private suspend fun saveLocked(owner: String): Boolean {
        if (owner !in _unsaved.value) return true                                   // (written with a later change)
        val (d, count) = editLock.withLock { memory[owner] to (changes[owner] ?: 0L) }
        val f = fileOf(owner)
        val ok = d == null || f == null || attempt { SafeFile(f, steps).write(gson.toJson(Saved(owner = owner, data = d))) }.isSuccess
        if (!ok) return false
        // written; a change made meanwhile isn't in it (its own write follows)
        editLock.withLock { if ((changes[owner] ?: 0L) == count) _unsaved.update { it - owner } }
        if (_unsaved.value.isEmpty()) synchronized(retryLock) { retrying = false }
        return true
    }

    /**
     * After a failed write: tried again by itself after each of [retryAfterMs] (once per spell of failing, until all
     * is written); if it's still failing then, [trouble] (once). Every later change, and [flush], try again too.
     */
    private fun retryLater() {
        synchronized(retryLock) {
            if (retrying) return
            retrying = true
        }
        scope.launch {
            for (wait in retryAfterMs) {
                delay(wait)
                if (flush()) return@launch
            }
            _trouble.tryEmit(Unit)
        }
    }

    // ------------------------------------------------------------------ files

    private class Saved(val v: Int = 1, val owner: String = "", val data: AccountData? = null)

    private fun fileOf(owner: String): File? = dir?.let { File(it, fileName(owner)) }

    /**
     * [owner]'s file, read and understood once, away from the screen's thread (signing in or out, and Settings →
     * Account, read a file the first time: until this was made, on the screen's thread, and each file twice). A file
     * that isn't theirs (another owner's under their name) is put aside like a damaged one.
     */
    private suspend fun load(owner: String): AccountData = withContext(Dispatchers.IO) {
        val f = fileOf(owner) ?: return@withContext AccountData()
        var found: AccountData? = null
        SafeFile(f, steps).read { text -> parse(text, owner)?.also { found = it } != null }
        found ?: AccountData()
    }

    private fun parse(text: String, owner: String): AccountData? = runCatching {
        val s = gson.fromJson(text, Saved::class.java)
        s?.data?.takeIf { s.owner == owner }?.sane()
    }.getOrNull()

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
            recentHidden = u.recentHidden ?: emptySet(), searches = u.searches ?: emptyList(), movingTo = u.movingTo,
        ).takeUnless { it.isEmpty }
    },
)

/**
 * The file system's steps a [SafeFile] takes, one by one (tests put faults in them: a full disk, a cut between two
 * steps, a file that can't be read).
 */
internal open class FileSteps {
    /** [bytes] in [file], whole, on the disk (not only in the system's memory) when this returns. */
    open fun write(file: File, bytes: ByteArray) {
        java.io.FileOutputStream(file).use { out ->
            out.write(bytes)
            out.flush()
            runCatching { out.fd.sync() }
        }
    }

    /** [from] renamed [to] (in one step: never half of either). */
    open fun move(from: File, to: File): Boolean = from.renameTo(to)

    /** The file's text; null when there's no file. Throws when it's there but can't be read. */
    open fun read(file: File): String? = if (file.exists()) file.readText() else null

    companion object Real : FileSteps()
}

/**
 * A file written safely: the new text to a file beside it, flushed to the disk, then moved over the old one (which is
 * kept as ".bak"). A TV switched off at any moment leaves the old or the new copy, never half of one (the newest
 * change can be the one lost: written a moment before, or not yet named on the disk). Reading: the file, else the copy
 * before it; a damaged file, or one that can't be read, is put aside (".bad-…", never deleted, never written over)
 * and the copy before it read.
 */
internal class SafeFile(private val file: File, private val steps: FileSteps = FileSteps.Real) {
    private val bak get() = File(file.path + ".bak")
    private val tmp get() = File(file.path + ".tmp")

    /** The text, the first of the file and its last copy that [valid] accepts; null when neither is there or good. */
    fun read(valid: (String) -> Boolean): String? {
        val main = runCatching { steps.read(file) }
        val text = main.getOrNull()
        if (text != null && valid(text)) return text
        // damaged, or there but unreadable: kept aside, so that no later write goes over it
        if (text != null || (main.isFailure && file.exists())) runCatching { steps.move(file, File(file.path + ".bad-" + System.currentTimeMillis())) }
        val old = runCatching { steps.read(bak) }.getOrNull()
        return old?.takeIf(valid)
    }

    fun write(text: String) {
        file.parentFile?.mkdirs()
        steps.write(tmp, text.toByteArray(Charsets.UTF_8))
        if (file.exists()) {
            bak.delete()
            if (!steps.move(file, bak)) file.copyTo(bak, overwrite = true)
        }
        if (!steps.move(tmp, file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
    }
}
