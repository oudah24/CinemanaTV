package com.cinematv.app.data.repo

/**
 * What the watch history on Cinemana looked like when it was last read whole: its first page and its last one (1.67).
 * Read again only when one of them changed: anything watched comes in at the top, and anything taken out moves the last
 * page's titles up. Two requests tell, where the whole list took up to 25, every few minutes of use. Once a day it's
 * read whole anyway.
 */
internal data class WatchedMark(val first: List<String> = emptyList(), val lastPage: Int = 0, val last: List<String> = emptyList(), val at: Long = 0L) {

    /** Whether the history is still as it was ([page]: the ids of one of its pages, asked from Cinemana). */
    suspend fun still(now: Long, page: suspend (Int) -> List<String>): Boolean {
        // (read back from a file: a damaged one counts for nothing)
        @Suppress("USELESS_ELVIS") val f = first ?: return false
        @Suppress("USELESS_ELVIS") val l = last ?: return false
        if (f.isEmpty() || now - at !in 0..WHOLE_EVERY_MS) return false
        return page(0) == f && (lastPage == 0 || page(lastPage) == l)
    }

    companion object {
        const val WHOLE_EVERY_MS = 24 * 3_600_000L

        /** From the pages read, in order (the empty one after the last included). */
        fun of(pages: List<List<String>>, now: Long): WatchedMark? {
            val last = pages.indexOfLast { it.isNotEmpty() }
            // (an empty page in between is one that didn't come: nothing to go by)
            if (last < 0 || pages.take(last).any { it.isEmpty() }) return null
            return WatchedMark(pages[0], last, pages[last], now)
        }
    }
}
