package com.cinematv.app.data.model

/**
 * Sort orders. `server` values are the official app's sortParam keys
 * (prefix + asc/desc: "" = date added, r_ = release year, stars_ = IMDb, views_, en_title_).
 * `local` sorts already-loaded lists (used where the server can't sort, e.g. My List).
 */
enum class SortOption(val label: String, val server: String, val serverOnly: Boolean = false) {
    ADDED("Recently added", "desc"),
    NEWEST("Newest", "r_desc"),
    OLDEST("Oldest", "r_asc"),
    RATING("Top rated", "stars_desc"),
    VIEWS("Most viewed", "views_desc", serverOnly = true),
    TITLE("A–Z", "en_title_asc");

    fun local(list: List<Video>): List<Video> = when (this) {
        ADDED, VIEWS -> list
        NEWEST -> list.sortedByDescending { it.year?.toIntOrNull() ?: 0 }
        OLDEST -> list.sortedBy { it.year?.toIntOrNull()?.takeIf { y -> y > 0 } ?: 9999 }
        RATING -> list.sortedByDescending { it.stars?.toDoubleOrNull() ?: 0.0 }
        TITLE -> list.sortedBy { it.title(false).lowercase() }
    }
}
