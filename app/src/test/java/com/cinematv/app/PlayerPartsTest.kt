package com.cinematv.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The player's parts (1.65) never reach back into the view model that runs them, and its decisions never touch the
 * player: each part has its own state, and what it needs comes in through its constructor or its calls. A part using
 * PlayerViewModel's internals would bring back one class doing everything (until 1.65, 1,232 lines, 105 members).
 */
class PlayerPartsTest {
    private val dir = listOf("src/main/java/com/cinematv/app/player", "app/src/main/java/com/cinematv/app/player")
        .map(::File).first { it.isDirectory }
    private fun code(part: String) =
        File(dir, "$part.kt").readText().replace(Regex("""//[^\n]*|/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), "")

    @Test fun `no part uses the view model`() {
        for (part in listOf("PlaybackRules", "Recovery", "TvCopy", "WatchRecord", "PlayerTracks", "PlayerState"))
            assertTrue("$part must not use PlayerViewModel", !Regex("""\bPlayerViewModel\b""").containsMatchIn(code(part)))
    }

    @Test fun `the decisions don't touch the player or the screen`() {
        for (part in listOf("PlaybackRules", "Recovery")) for (word in listOf("ExoPlayer", "viewModelScope", "MutableStateFlow", "PlayerUi"))
            assertTrue("$part must not use $word", !Regex("""\b$word\b""").containsMatchIn(code(part)))
    }

    @Test fun `what's written down about watching goes through the record only`() {
        // the player's places and history are written for the account it was opened for: one place does it
        val vm = code("PlayerViewModel")
        for (write in listOf("saveProgressFor", "logWatched", "rememberFinishedShow", "clearNewEpisode"))
            assertTrue("PlayerViewModel must leave $write to WatchRecord", !Regex("""\b$write\b""").containsMatchIn(vm))
    }

    @Test fun `an audio track's language by its name`() {
        val before = java.util.Locale.getDefault()
        java.util.Locale.setDefault(java.util.Locale.ENGLISH)
        try {
            assertEquals("Arabic", com.cinematv.app.player.trackLanguageName("ar"))
            assertEquals("English", com.cinematv.app.player.trackLanguageName("en-US"))   // a tag, not a name taken whole
            assertEquals("und", com.cinematv.app.player.trackLanguageName("und"))         // none known: as the file says
        } finally {
            java.util.Locale.setDefault(before)
        }
    }
}
