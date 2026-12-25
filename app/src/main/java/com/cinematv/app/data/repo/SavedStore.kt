package com.cinematv.app.data.repo

import com.cinematv.app.attempt

import android.database.sqlite.SQLiteDatabase
import java.io.File

/**
 * A small database on the TV for what the app learns about titles as it goes (the cards' pictures, what's
 * written on them, the titles' languages…), as named stores of key → value. Read whole once, at start; then
 * only what changed is written, all in one go: a crash or a full disk never spoils the rest (a file rewritten
 * whole each time could). When the database can't be used, nothing is kept (things are looked up again).
 */
internal class SavedStore(private val file: File?) {
    class Row(val key: String, val value: String, val at: Long)

    /** A change to write: [value] null removes the key. [at]: when it was learnt (the oldest go first). */
    class Change(val store: String, val key: String, val value: String?, val at: Long)

    private val db: SQLiteDatabase? by lazy {
        val f = file ?: return@lazy null
        fun open() = SQLiteDatabase.openOrCreateDatabase(f, null).apply {
            execSQL("CREATE TABLE IF NOT EXISTS kv (s TEXT NOT NULL, k TEXT NOT NULL, v TEXT NOT NULL, at INTEGER NOT NULL, PRIMARY KEY (s, k))")
        }
        // a damaged database starts afresh (everything in it can be looked up again)
        runCatching { open() }.recoverCatching { SQLiteDatabase.deleteDatabase(f); open() }.getOrNull()
    }

    val works: Boolean get() = db != null

    /** Nothing kept yet (a new database). */
    fun isEmpty(): Boolean =
        runCatching { db?.rawQuery("SELECT 1 FROM kv LIMIT 1", null)?.use { !it.moveToFirst() } }.getOrNull() ?: true

    /** A store's rows: the newest [keep] (the older ones are dropped). */
    fun read(store: String, keep: Int): List<Row> = runCatching {
        val d = db ?: return emptyList()
        d.execSQL(
            "DELETE FROM kv WHERE s = ? AND k IN (SELECT k FROM kv WHERE s = ? ORDER BY at DESC LIMIT -1 OFFSET $keep)",
            arrayOf(store, store),
        )
        d.rawQuery("SELECT k, v, at FROM kv WHERE s = ?", arrayOf(store)).use { c ->
            val out = ArrayList<Row>(c.count)
            while (c.moveToNext()) out += Row(c.getString(0), c.getString(1), c.getLong(2))
            out
        }
    }.getOrDefault(emptyList())

    /** Writes [changes] all together (all or nothing); false when they couldn't be written. */
    fun write(changes: List<Change>): Boolean {
        val d = db ?: return false
        if (changes.isEmpty()) return true
        return runCatching {
            d.beginTransaction()
            try {
                d.compileStatement("INSERT OR REPLACE INTO kv (s, k, v, at) VALUES (?, ?, ?, ?)").use { put ->
                    d.compileStatement("DELETE FROM kv WHERE s = ? AND k = ?").use { del ->
                        for (c in changes) {
                            if (c.value != null) {
                                put.bindString(1, c.store); put.bindString(2, c.key); put.bindString(3, c.value); put.bindLong(4, c.at)
                                put.executeInsert()
                            } else {
                                del.bindString(1, c.store); del.bindString(2, c.key)
                                del.executeUpdateDelete()
                            }
                        }
                    }
                }
                d.setTransactionSuccessful()
            } finally {
                d.endTransaction()
            }
            true
        }.getOrDefault(false)
    }
}

/**
 * A small file of what the app has learnt ([name]: Home's last rows, the cards' pictures and the text reader's
 * answers), kept in the app's own files: Android never clears those to make room, while it may clear the cache
 * whenever the TV runs short of space (the videos kept there can take much of it), and then Home starts from
 * nothing and every card looks its pictures up again. One kept in the cache before 1.58 is moved over, once (with
 * a database's own side files). Without [keepDir] (tests), the cache as before.
 */
internal fun keptFile(cacheDir: File?, keepDir: File?, name: String): File? {
    if (keepDir == null) return cacheDir?.resolve(name)
    val kept = keepDir.resolve(name)
    val old = cacheDir?.resolve(name) ?: return kept
    if (!kept.exists() && old.exists()) runCatching {
        // a database's side files first, then the file itself (a start that stops halfway finds the old one)
        for (side in listOf("-wal", "-shm", "-journal")) {
            val f = File(old.path + side)
            if (f.exists()) f.renameTo(File(kept.path + side))
        }
        if (!old.renameTo(kept)) { old.copyTo(kept, overwrite = true); old.delete() }
    }
    return kept
}
