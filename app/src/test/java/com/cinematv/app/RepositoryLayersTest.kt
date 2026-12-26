package com.cinematv.app

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The repository's parts depend in one direction only (1.65): Library and Catalog use nothing above them; the parts
 * built on them never use the repository that wires them. A part reaching up again would bring back the tangle the
 * split removed (each of the old file's 12 sections used 2 to 6 others).
 */
class RepositoryLayersTest {
    private val dir = listOf("src/main/java/com/cinematv/app/data/repo", "app/src/main/java/com/cinematv/app/data/repo")
        .map(::File).first { it.isDirectory }
    private fun uses(part: String, other: String): Boolean {
        val code = File(dir, "$part.kt").readText().replace(Regex("""//[^\n]*|/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), "")
        return Regex("""\b$other\b""").containsMatchIn(code)
    }

    @Test fun `each part uses only those below it`() {
        val above = mapOf(
            "Library" to listOf("Catalog", "Recommendations", "TitleSearch", "People", "Subscriptions", "EpisodeLooks", "CinemanaRepository"),
            "Catalog" to listOf("Library", "Recommendations", "TitleSearch", "People", "Subscriptions", "EpisodeLooks", "CinemanaRepository"),
            "Recommendations" to listOf("TitleSearch", "People", "Subscriptions", "EpisodeLooks", "CinemanaRepository"),
            "TitleSearch" to listOf("People", "Subscriptions", "EpisodeLooks", "CinemanaRepository"),
            "People" to listOf("Subscriptions", "EpisodeLooks", "CinemanaRepository"),
            "Subscriptions" to listOf("Library", "Recommendations", "TitleSearch", "People", "EpisodeLooks", "CinemanaRepository"),
            "EpisodeLooks" to listOf("Library", "Recommendations", "TitleSearch", "People", "Subscriptions", "CinemanaRepository"),
        )
        for ((part, never) in above) for (other in never)
            assertTrue("$part must not use $other", !uses(part, other))
    }

    @Test fun `what's learnt about titles - each part uses only those below it`() {
        // (until 1.65 one class, Backdrops; now: the pure names and the client at the bottom, then the database, the
        // languages, the matcher, and the parts each page uses; Backdrops wires them and none of them knows it)
        val parts = listOf("Tmdb", "TitleNames", "KeptFacts", "TitleLanguages", "TmdbMatcher", "TitleBackgrounds", "CardLooks",
            "PictureWriting", "EpisodesOnTmdb", "TitleExtras")
        val classOf = mapOf("KeptFacts" to "FactKeeper")
        val may = mapOf(
            "Tmdb" to emptyList(), "TitleNames" to emptyList(), "KeptFacts" to emptyList(),
            "TitleLanguages" to listOf("KeptFacts"),
            "TmdbMatcher" to listOf("Tmdb", "TitleLanguages"),
            "TitleBackgrounds" to listOf("Tmdb", "TmdbMatcher", "KeptFacts"),
            "CardLooks" to listOf("Tmdb", "TmdbMatcher", "TitleLanguages", "TitleBackgrounds", "KeptFacts"),
            "PictureWriting" to listOf("KeptFacts"),
            "EpisodesOnTmdb" to listOf("Tmdb", "TmdbMatcher", "KeptFacts"),
            "TitleExtras" to listOf("Tmdb", "TmdbMatcher"),
        )
        for (part in parts) for (other in parts + "Backdrops") {
            if (other == part || other in may.getValue(part) || other == "TitleNames") continue
            assertTrue("$part must not use $other", !uses(part, classOf[other] ?: other))
        }
    }

    @Test fun `the data layer uses no screen, no part of one, and not the player`() {
        // The app's words (ui/Strings.kt: t(), Strings.arabic) are every layer's; nothing else above the data layer.
        val data = requireNotNull(dir.parentFile)
        val above = listOf("com.cinematv.app.ui.components", "com.cinematv.app.ui.screens", "com.cinematv.app.ui.theme",
            "com.cinematv.app.player")
        for (f in data.walkTopDown().filter { it.extension == "kt" }) {
            val code = f.readText().replace(Regex("""//[^\n]*|/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), "")
            for (a in above) assertTrue("${f.name} must not use $a", a !in code)
        }
    }
}
