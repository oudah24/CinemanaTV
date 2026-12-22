package com.cinematv.app

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Every phrase the app shows through t("…") has its Arabic in ui/Strings.kt, once. Read from the app's own source
 * files (the build runs the tests in the app's folder), so a phrase added without its Arabic stops the build.
 */
class TranslationsTest {
    private val sources: File =
        listOf(File("src/main/java"), File("app/src/main/java")).firstOrNull { it.isDirectory }
            ?: error("The app's source folder (src/main/java) wasn't found from ${File("").absolutePath}")

    private val stringsFile = sources.resolve("com/cinematv/app/ui/Strings.kt")

    /** The English phrases in Strings.kt's table, as written ("English" to "Arabic"), in order, doubles included. */
    private fun tableKeys(): List<String> =
        Regex(""""((?:[^"\\]|\\.)*)"\s+to\s+"""").findAll(stringsFile.readText(Charsets.UTF_8)).map { it.groupValues[1] }.toList()

    @Test fun `every t() phrase has its Arabic`() {
        val keys = tableKeys().toSet()
        val call = Regex("""\bt\(\s*"((?:[^"\\$]|\\.)*)"\s*\)""")
        val missing = sources.walkTopDown().filter { it.isFile && it.extension == "kt" }.flatMap { f ->
            call.findAll(f.readText(Charsets.UTF_8)).map { it.groupValues[1] }.filter { it !in keys }.map { "${f.name}: \"$it\"" }
        }.toSortedSet()
        assertTrue("Phrases without Arabic in ui/Strings.kt:\n" + missing.joinToString("\n"), missing.isEmpty())
    }

    @Test fun `no phrase is in the table twice (the second would silently win)`() {
        val keys = tableKeys()
        val twice = keys.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        assertTrue("In ui/Strings.kt twice:\n" + twice.joinToString("\n"), twice.isEmpty())
    }

    @Test fun `the table was read (a sanity check for the two above)`() {
        assertTrue("Strings.kt's table looks empty", tableKeys().size > 100)
    }
}
