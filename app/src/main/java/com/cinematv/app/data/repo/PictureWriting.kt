package com.cinematv.app.data.repo

import com.cinematv.app.data.repo.Facts.TEXT
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * What the text reader found written on pictures (the title big or tiny, twice, other writing, nothing) and in which
 * corners, by picture; a picture is read once and the answer kept in the small database. Cards decide with it
 * ([CardArt.decide]) and put their labels where nothing is written. Until 1.65 part of Backdrops.
 */
internal class PictureWriting(cacheDir: File?, private val keeper: FactKeeper) : Kept {
    // ------------------------------------------------------------ what's written on the pictures (text reader)

    /** Picture -> what the text reader found written on it. Kept on the TV (a picture is read once). */
    private val writings = ConcurrentHashMap<String, Writing>()

    /**
     * Pictures read by an earlier version, which didn't look for a title written twice or for writing it
     * can't read: read again when a card shows them (their answer counts meanwhile).
     */
    private val oldWritings: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Where earlier versions kept them: moved into the database once. */
    private val writingFile = cacheDir?.resolve("titletext.json")

    /**
     * Picture -> which of its corners have writing in them ([Corners]: where a card's label mustn't go). Known for
     * pictures read since 1.41.
     */
    private val writingCorners = ConcurrentHashMap<String, Int>()

    /** What's written on the picture at [url], when it was read already (null = not read yet). */
    fun writing(url: String): Writing? = writings[url]

    /** Which corners of the picture at [url] have writing in them ([Corners]); null = not known. */
    fun cornersOf(url: String): Int? = writingCorners[url]

    /** Read by an earlier version (see [oldWritings]). */
    fun writingIsOld(url: String): Boolean = url in oldWritings

    /** Notes what the text reader found on the picture at [url] (and in which of its [corners]). */
    fun noteWriting(url: String, w: Writing, corners: Int? = null) {
        val wasOld = oldWritings.remove(url)
        val newCorners = corners != null && writingCorners.put(url, corners) != corners
        if (writings.put(url, w) != w || wasOld || newCorners) changed(TEXT, url)
    }

    private fun readWritings() {
        runCatching {
            val j = JSONObject(writingFile?.takeIf { it.exists() }?.readText() ?: return@runCatching)
            j.keys().forEach { k ->
                val code = j.optString(k)
                val w = writingOf(code) ?: return@forEach
                val url = unpack(k)
                if (writings.putIfAbsent(url, w) == null && !readByThisReader(code)) oldWritings.add(url)
            }
        }
    }

    /** Notes a change to keep ([key] in [name]): saved a few seconds later ([FactKeeper]). */
    private fun changed(name: String, key: String) = keeper.changed(name, key)

    // ------------------------------------------------------------ kept in the small database

    override val stores = setOf(TEXT)

    override fun row(store: String, key: String) = SavedStore.Change(store, pack(key), writings[key]?.let { w ->
        writingCode(w, old = key in oldWritings, corners = writingCorners[key])
    }, System.currentTimeMillis())

    override fun read(db: SavedStore) {
        db.read(TEXT, 8000).forEach { r ->
            val w = writingOf(r.value) ?: return@forEach
            val url = unpack(r.key)
            if (writings.putIfAbsent(url, w) == null) {
                if (!readByThisReader(r.value)) oldWritings.add(url)
                cornersIn(r.value)?.let { writingCorners[url] = it }
            }
        }
    }

    override fun readOld(): Map<String, Collection<String>> {
        readWritings()
        return mapOf(TEXT to writings.keys)
    }

    override val oldFiles get() = listOf(writingFile)

}

// What the reader found on a picture as the small database keeps it (tested: PictureWritingTest).

/** The text reader's version, saved with each answer (3 = 1.40: "written twice" with the same words). */
private const val READER = "3"
/** The corners with writing in them are saved as this letter + their bits (1.42; see [cornersIn]). */
private const val CORNERS_FROM = 'g'

/**
 * Saved as the reader's version + a letter ([READER] now) + (since 1.41) its corners as one character
 * ([CORNERS_FROM] + the corners' bits, since 1.42: corners as wide as a card's badge; 1.41's narrower ones, one
 * hex digit, are read again when a card needs them); anything else was read by an earlier version of the reader
 * (it's read again before a card uses it: each version reads titles better, 1.40's "written twice").
 */
internal fun writingOf(code: String): Writing? = when (if (code.length >= 2 && code[0].isDigit()) code[1] else code.firstOrNull()) {
    'B' -> Writing.BIG; 'S' -> Writing.SMALL; 'N' -> Writing.NONE; 'T' -> Writing.TWICE; 'O' -> Writing.OTHER
    else -> null
}

/** Read by this version of the reader ([READER]): an earlier one's answer is read again before a card uses it. */
internal fun readByThisReader(code: String) = code.length in 2..3 && code.startsWith(READER)

internal fun cornersIn(code: String): Int? =
    code.takeIf { it.length == 3 && readByThisReader(it) }?.get(2)?.let { c -> (c - CORNERS_FROM).takeIf { it in 0..15 } }

private fun letterOf(w: Writing) = when (w) { Writing.BIG -> "B"; Writing.SMALL -> "S"; Writing.NONE -> "N"; Writing.TWICE -> "T"; Writing.OTHER -> "O" }

/** [w] as it's kept: the reader's version (1: an earlier one's answer, [old]) and its letter, then its [corners]. */
internal fun writingCode(w: Writing, old: Boolean, corners: Int?): String =
    letterOf(w).let { if (old) "1$it" else "$READER$it" + (corners?.let { c -> (CORNERS_FROM + c).toString() } ?: "") }
