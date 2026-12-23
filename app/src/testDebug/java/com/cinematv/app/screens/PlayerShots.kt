package com.cinematv.app.screens

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cinematv.app.data.model.Subtitle
import com.cinematv.app.data.model.TranscodedFile
import com.cinematv.app.player.ControlsActions
import com.cinematv.app.player.ControlsFocus
import com.cinematv.app.player.PlayerControls
import com.cinematv.app.player.PlayerUi
import com.cinematv.app.ui.Strings
import com.cinematv.app.ui.theme.CinemaTheme
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The player's controls (PlayerControls, drawn from the player's state alone) over a film's still: paused on a series
 * episode, the highlight on Play, in English and Arabic.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class PlayerShots {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @After fun english() { Strings.arabic = false }

    /** A film (no episodes) over a bright, snowy picture: the hardest place for the controls to be read. */
    private fun film(arabic: Boolean): PlayerUi {
        val film = Fake.video(2)
        return PlayerUi(
            loading = false, video = film, title = if (arabic) film.arTitle!! else film.enTitle!!, subtitleLine = "2023",
            streams = listOf(TranscodedFile(resolution = "1080p"), TranscodedFile(resolution = "720p"), TranscodedFile(resolution = "480p")),
            streamIndex = 1, subtitles = listOf(Subtitle("English", "en", "vtt", "")), subtitleIndex = -1,
            isPlaying = false, wantPlay = false, positionMs = 3_725_000, durationMs = 6_840_000, bufferedMs = 3_900_000,
        )
    }

    private fun ui(arabic: Boolean): PlayerUi {
        val show = Fake.video(1)
        val episodes = (1..8).map { e -> show.copy(nb = "77$e", rootSeries = show.id, season = "1", episodeNummer = "$e") }
        return PlayerUi(
            loading = false, video = episodes[2], title = if (arabic) show.arTitle!! else show.enTitle!!,
            subtitleLine = if (arabic) "\u2066S1 · E3\u2069  ·  ميناء الزجاج" else "S1 · E3  ·  Glass Harbour",
            streams = listOf(TranscodedFile(resolution = "1080p"), TranscodedFile(resolution = "720p")), streamIndex = 0,
            subtitles = listOf(Subtitle("Arabic", "ar", "vtt", ""), Subtitle("English", "en", "vtt", "")), subtitleIndex = 0,
            next = episodes[3], isPlaying = false, wantPlay = false,
            positionMs = 1_294_000, durationMs = 2_640_000, bufferedMs = 1_560_000,
            episodes = episodes, currentId = episodes[2].id,
        )
    }

    private fun controls(arabic: Boolean, name: String, keys: List<Key> = emptyList(), still: Int = 1, state: PlayerUi = ui(arabic)) {
        Strings.arabic = arabic
        val play = FocusRequester()
        val focus = ControlsFocus(play, FocusRequester(), FocusRequester(), FocusRequester(), FocusRequester()) { Modifier }
        val act = ControlsActions(seekBy = {}, toggle = {}, hide = {}, open = { _, _ -> }, next = {})
        compose.mainClock.autoAdvance = false
        compose.activity.setContent {
            val input = LocalInputModeManager.current
            SideEffect { input.requestInputMode(InputMode.Keyboard) }
            CompositionLocalProvider(LocalLayoutDirection provides if (arabic) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                CinemaTheme {
                    Box(Modifier.fillMaxSize()) {
                        coil.compose.AsyncImage(
                            model = Fake.backdrop(still), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                        )
                        AnimatedVisibility(visible = true) { PlayerControls(state, focus, act, onPoke = {}) }
                    }
                }
            }
        }
        compose.settle(1_500)
        compose.runOnUiThread { play.requestFocus() }
        compose.settle(1_200)
        for (k in keys) compose.press(k)
        compose.settle(900)
        compose.activity.window.decorView.captureRoboImage("build/screens/$name.png")
    }

    @Test fun controlsEnglish() = controls(false, "20-player")

    @Test fun controlsArabic() = controls(true, "21-player-ar")

    /** Up from Play: the timeline has the highlight (its dot grows, the time above it). */
    @Test fun timeline() = controls(false, "22-player-timeline", listOf(Key.DirectionUp))

    /** The last button at the end, in Arabic (the left): its name ends on the margin. */
    @Test fun lastButtonArabic() = controls(true, "23-player-ar-next", List(3) { Key.DirectionLeft })

    /** The first button at the start: its name starts on the margin, with the subtitles in use. */
    @Test fun firstButton() = controls(false, "24-player-subtitles", List(4) { Key.DirectionLeft })

    /** A film over snow, the first button in Arabic (the right): its name starts on the margin there. */
    @Test fun brightArabic() = controls(true, "25-player-bright-ar", List(4) { Key.DirectionRight }, still = 2, state = film(true))

    /** The same film in English, the highlight on Play. */
    @Test fun bright() = controls(false, "26-player-bright", still = 2, state = film(false))
}
