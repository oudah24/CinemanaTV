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
}
