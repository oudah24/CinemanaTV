package com.cinematv.app.data.repo

import com.cinematv.app.attempt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** The small database's stores, one per kind of thing learnt about titles (who writes each: [Kept.stores]). */
internal object Facts {
    const val ART = "art"; const val TEXT = "text"; const val LANG = "lang"; const val VOTES = "votes"; const val FIRST = "first"
    const val CHECKED = "checked"; const val ACAST = "acast"; const val KCAST = "kcast"; const val TWIN = "twin"
    const val LOOK = "look"; const val EPNAMES = "epnames"
}

/** A part of what's learnt about titles that's kept in the small database: it writes and reads its own [stores]. */
internal interface Kept {
    /** The stores it writes ([Facts]). */
    val stores: Set<String>
    /** [key] of [store] as the database keeps it (no value: removed). */
    fun row(store: String, key: String): SavedStore.Change
    /** Reads its stores (once, at start). */
    fun read(db: SavedStore)
    /** The files earlier versions kept, read (when the database is new, or can't be used): the keys read, by store. */
    fun readOld(): Map<String, Collection<String>> = emptyMap()
    /** Those files: deleted once what they held is in the database. */
    val oldFiles: List<File?> get() = emptyList()
}

private const val TMDB_IMAGES = "https://image.tmdb.org/t/p/"

/** Picture addresses are kept without TMDB's part every one shares. */
internal fun pack(url: String) = url.removePrefix(TMDB_IMAGES)
internal fun unpack(v: String) = when {
    v.isEmpty() || v == "null" -> ""
    v.startsWith("http") -> v
    else -> TMDB_IMAGES + v
}

/**
 * Keeps what the TV learns about titles (their languages, cards, what's written on pictures…) in the small database: a
 * change a part notes ([changed]) is written a few seconds later with the others made meanwhile, each part writing its
 * own rows ([Kept]); everything is read once at start ([loadSaved]). Until 1.65 part of Backdrops. [parts]: who keeps
 * what (asked when saving and reading, once they're all built).
 */
internal class FactKeeper(file: File?, private val scope: CoroutineScope, private val parts: () -> List<Kept>) {
    private val store = SavedStore(file)
    /** What changed since the last save: store -> keys. */
    private val dirty = ConcurrentHashMap<String, MutableSet<String>>()

    private val saveLock = Any()

    private var saveJob: kotlinx.coroutines.Job? = null

    private var savePending = false

    /** Notes a change to keep ([key] in [name]): saved a few seconds later, with the others made meanwhile. */
    fun changed(name: String, key: String) {
        dirty.getOrPut(name) { ConcurrentHashMap.newKeySet() }.add(key)
        saveSoon()
    }

    private fun saveSoon() {
        synchronized(saveLock) {
            savePending = true
            if (saveJob?.isActive == true) return
            saveJob = scope.launch {
                while (true) {
                    kotlinx.coroutines.delay(5_000)
                    synchronized(saveLock) {
                        if (!savePending) { saveJob = null; return@launch }
                        savePending = false
                    }
                    attempt { save() }
                }
            }
        }
    }

    /** Saves what changed, now (the app goes to the background, where it may be closed). */
    fun saveNow() {
        scope.launch { attempt { save() } }
    }

    /** Writes what changed in one go; false when it couldn't (tried again with the next change). */
    @Synchronized private fun save(): Boolean {
        if (!store.works) { dirty.clear(); return false }
        val taken = HashMap<String, List<String>>()
        val rows = ArrayList<SavedStore.Change>()
        for ((name, keys) in dirty) {
            val now = keys.toList()
            if (now.isEmpty()) continue
            keys.removeAll(now.toSet())
            taken[name] = now
            now.forEach { k -> rows += row(name, k) }
        }
        if (rows.isEmpty() || store.write(rows)) return true
        taken.forEach { (name, keys) -> dirty.getOrPut(name) { ConcurrentHashMap.newKeySet() }.addAll(keys) }
        return false
    }

    private val readStarted = java.util.concurrent.atomic.AtomicBoolean(false)

    private val savedRead = kotlinx.coroutines.CompletableDeferred<Unit>()
    /** Whether [loadSaved] is done. */
    val ready: Boolean get() = savedRead.isCompleted

    /**
     * Reads what was saved (once, at start) so cards and backgrounds can use it straight away. Everyone
     * who asks waits until it's read (Home shows its cards after this, so no card starts as a plain one
     * just because the list wasn't read yet, then changes).
     */
    suspend fun loadSaved() {
        if (readStarted.compareAndSet(false, true)) {
            try {
                withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) { attempt { readSaved() } }
            } finally { savedRead.complete(Unit) }
        } else savedRead.await()
    }

    /** Each store's part (asked once all are built: the first save or read). */
    private val owners: Map<String, Kept> by lazy { parts().flatMap { p -> p.stores.map { it to p } }.toMap() }

    /** A change as the database keeps it, written by the part that keeps its store (none: removed). */
    private fun row(name: String, k: String): SavedStore.Change =
        owners[name]?.row(name, k) ?: SavedStore.Change(name, k, null, System.currentTimeMillis())

    /** Everything kept on the TV, read once at start ([loadSaved]). */
    private fun readSaved() {
        if (!store.works || store.isEmpty()) {
            // the files earlier versions kept: moved into the database (once); only read when it can't be used
            val moved = parts().map { it.readOld() }
            if (!store.works) return
            for (m in moved) for ((name, keys) in m) dirty.getOrPut(name) { ConcurrentHashMap.newKeySet() }.addAll(keys)
            if (save()) parts().flatMap { it.oldFiles }.forEach { f -> runCatching { f?.delete() } }
            return
        }
        parts().forEach { it.read(store) }
    }
}
