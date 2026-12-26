package com.cinematv.app.screens

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Tune
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.cinematv.app.player.clockText
import com.cinematv.app.ui.components.AppDialog
import com.cinematv.app.ui.components.ChoiceList
import com.cinematv.app.ui.components.DialogAction
import com.cinematv.app.ui.components.LocalPanelAtStart
import com.cinematv.app.ui.components.SidePanel
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cinematv.app.data.model.Subtitle
import com.cinematv.app.data.model.TranscodedFile
import com.cinematv.app.player.CONTROLS_CLEAR
import com.cinematv.app.player.ControlsActions
import com.cinematv.app.player.ControlsFocus
import com.cinematv.app.player.EpisodesPanel
import com.cinematv.app.player.PlayerControls
import com.cinematv.app.player.PlayerUi
import com.cinematv.app.player.UpNextCard
import com.cinematv.app.ui.Labels
import com.cinematv.app.ui.Strings
import com.cinematv.app.ui.t
import com.cinematv.app.ui.theme.CinemaTheme
import com.cinematv.app.ui.theme.Ui
import com.github.takahirom.roborazzi.captureRoboImage
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.onSizeChanged
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The player over a film's still: its controls (PlayerControls, drawn from the player's state alone) paused on a series
 * episode or a film, with the highlight on different buttons, and the Up next card at an episode's end; in English and
 * Arabic.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class PlayerShots {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    // the same "Ends at" in every run (24 Dec 2026, 20:00 UTC): only real changes show when compared with approved screens
    @org.junit.Before fun fixedClock() { com.cinematv.app.ui.components.WallClock.now = { 1_798_142_400_000L } }

    @After fun english() { Strings.arabic = false; com.cinematv.app.ui.components.WallClock.now = { System.currentTimeMillis() } }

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

    private fun episode(arabic: Boolean): PlayerUi {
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

    /**
     * The scene: [still] full screen, the controls for [state] when [controls], the Up next card when [upNext] (its
     * picture [nextPicture]); the highlight on Play (else on the card's button), then [keys] pressed.
     */
    private fun shot(
        arabic: Boolean, name: String, state: PlayerUi = episode(arabic), still: Int = 1, controls: Boolean = true,
        upNext: Boolean = false, nextPicture: String? = Fake.backdrop(5), keys: List<Key> = emptyList(),
    ) {
        Strings.arabic = arabic
        val play = FocusRequester()
        val nextButton = FocusRequester()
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
                        if (controls) AnimatedVisibility(visible = true) { PlayerControls(state, focus, act, onPoke = {}) }
                        // placed as the player places it
                        if (upNext) Box(Modifier.align(Alignment.BottomEnd).padding(end = Ui.Edge, bottom = if (controls) CONTROLS_CLEAR else 48.dp)) {
                            UpNextCard(
                                episode = Labels.episode(1, 4), name = if (arabic) "غرفة الفانوس" else "The Lantern Room",
                                picture = nextPicture, number = 4, button = t("Next episode in") + " " + Labels.seconds(14), counting = 0.45f,
                                focus = nextButton, onPlay = {},
                                // as the player gives it: the text at the countdown's first second (it started at 25)
                                buttonWidest = t("Next episode in") + " " + Labels.seconds(25),
                            )
                        }
                    }
                }
            }
        }
        compose.settle(1_500)
        compose.runOnUiThread { (if (controls) play else nextButton).requestFocus() }
        compose.settle(1_200)
        for (k in keys) compose.press(k)
        compose.settle(900)
        compose.activity.window.decorView.captureRoboImage("build/screens/$name.png")
    }

    /** A player moment built as PlayerScreen builds it: [still] (or black, null) under [content]. */
    private fun moment(arabic: Boolean, name: String, still: Int?, content: @Composable BoxScope.() -> Unit) {
        Strings.arabic = arabic
        compose.mainClock.autoAdvance = false
        compose.activity.setContent {
            val input = LocalInputModeManager.current
            SideEffect { input.requestInputMode(InputMode.Keyboard) }
            CompositionLocalProvider(LocalLayoutDirection provides if (arabic) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                CinemaTheme {
                    Box(Modifier.fillMaxSize().background(Color.Black)) {
                        if (still != null) coil.compose.AsyncImage(
                            model = Fake.backdrop(still), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                        )
                        content()
                    }
                }
            }
        }
        compose.settle(2_600)
        compose.activity.window.decorView.captureRoboImage("build/screens/$name.png")
    }

    /** Opening a title begun before: "Resume or start over?" (asked before the video loads: a black screen). */
    private fun resume(arabic: Boolean, name: String) {
        val ui = episode(arabic)
        moment(arabic, name, still = null) {
            AppDialog(
                ui.title, subtitle = ui.subtitleLine,
                actions = listOf(
                    DialogAction(t("Resume from") + " ${clockText(1_294_000)}", Icons.Default.PlayArrow) {},
                    DialogAction(t("Start from the beginning"), Icons.Default.Replay) {},
                ),
            )
        }
    }

    @Test fun resumeDialog() = resume(false, "30-resume")

    @Test fun resumeDialogArabic() = resume(true, "31-resume-ar")

    /** The Subtitles panel, from the start of the screen over the paused picture (dimmed as the player dims it). */
    @Test fun subtitlesPanel() {
        val ui = episode(false)
        moment(false, "32-subtitles-panel", still = 1) {
            Box(Modifier.fillMaxSize().background(Ui.PlayerDim))
            CompositionLocalProvider(LocalPanelAtStart provides true) {
                Box(Modifier.align(Alignment.CenterStart)) {
                    SidePanel(t("Subtitles")) {
                        ChoiceList(
                            listOf("-1" to t("Off")) + ui.subtitles.mapIndexed { i, sub -> i.toString() to sub.label },
                            ui.subtitleIndex.toString(), onPick = {},
                            extra = listOf(t("Subtitle style") to {}), extraIcon = Icons.Default.Tune,
                        )
                    }
                }
            }
        }
    }

    /** Subtitle style while watching, the TV's own font chosen (the Font row last), in Arabic. */
    @Test fun subtitleStyleClassicArabic() {
        moment(true, "35-subtitle-style-classic-ar", still = 1) {
            Box(Modifier.fillMaxSize().background(Ui.PlayerDim))
            CompositionLocalProvider(LocalPanelAtStart provides true) {
                Box(Modifier.align(Alignment.CenterStart)) {
                    com.cinematv.app.player.SubtitleStylePanel(
                        com.cinematv.app.data.repo.AppSettings(subFont = "tv"), delayMs = 0L, onTiming = {}, update = {},
                    )
                }
            }
        }
    }

    /**
     * The Episodes panel, from the end of the screen (as the player opens it): the episodes' stills and names, the one
     * playing, two watched, one begun.
     */
    private fun episodesPanel(arabic: Boolean, name: String) {
        val ui = episode(arabic)
        val names = listOf("Pilot", "Low Water", "Glass Harbour", "The Lantern Room", "Salt", "Undertow", "Night Ferry", "High Tide")
        val namesAr = listOf("البداية", "جزر", "ميناء الزجاج", "غرفة الفانوس", "ملح", "تيار خفي", "عبّارة الليل", "المدّ العالي")
        val extras = com.cinematv.app.data.repo.EpisodeExtras(
            names = ui.episodes.mapIndexed { i, e -> e.id to (if (arabic) namesAr else names)[i] }.toMap(),
            images = ui.episodes.mapIndexed { i, e -> e.id to Fake.backdrop(i + 3) }.toMap(),
        )
        val minute = 60_000L
        val progress = mapOf(
            ui.episodes[0].id to com.cinematv.app.data.repo.ProgressEntry(ui.episodes[0].id, 44 * minute, 44 * minute, 1L),
            ui.episodes[1].id to com.cinematv.app.data.repo.ProgressEntry(ui.episodes[1].id, 44 * minute, 44 * minute, 2L),
            ui.episodes[2].id to com.cinematv.app.data.repo.ProgressEntry(ui.episodes[2].id, 21 * minute, 44 * minute, 3L),
        )
        moment(arabic, name, still = 1) {
            Box(Modifier.fillMaxSize().background(Ui.PlayerDim))
            CompositionLocalProvider(LocalPanelAtStart provides false) {
                Box(Modifier.align(Alignment.CenterEnd)) {
                    EpisodesPanel(ui.episodes, ui.currentId, progress, arabic, ui.title, Fake.video(1).id, extras) {}
                }
            }
        }
    }

    @Test fun episodes() = episodesPanel(false, "33-episodes-panel")

    @Test fun episodesArabic() = episodesPanel(true, "34-episodes-panel-ar")

    /** Playback details, every line that can be there: they fit above the timeline, and none is cut. */
    private fun details(ar: Boolean, name: String) {
        com.cinematv.app.ui.Strings.arabic = ar
        val stats = com.cinematv.app.player.PlaybackStats(
            video = "3840×1920 · 24 fps · H.264 · 21.9 Mbps", quality = "1080p (" + com.cinematv.app.ui.t("preferred:") + " 2160p)",
            decoder = "OMX.amlogic.avc.decoder.awesome (" + com.cinematv.app.ui.t("the TV's chip") + ")", dropped = "5 / 22325 (0.02 %)",
            loaded = "46 s", onTv = "15 min", speed = com.cinematv.app.player.loadSpeedText(43_000_000, 43_000_000, com.cinematv.app.ui.t("in the background:")),
            pictureIn = com.cinematv.app.player.pictureInText(800, 500, 1_600, com.cinematv.app.ui.t("file open:"), com.cinematv.app.ui.t("from Play:")),
            stops = "2 (14 s)", changed = com.cinematv.app.ui.t("Slow connection: switched to") + " 1080p",
        )
        compose.mainClock.autoAdvance = false
        compose.activity.setContent {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalLayoutDirection provides if (ar) androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr,
            ) {
                com.cinematv.app.ui.theme.CinemaTheme {
                    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF3A4048))) {
                        com.cinematv.app.player.DetailLines(
                            com.cinematv.app.player.detailLines(
                                stats, "3840×2160 · 59.94 Hz",
                                com.cinematv.app.ui.t("no: the TV didn't switch to") + " 24 Hz (" + com.cinematv.app.ui.t("its Match Original Frame Rate setting") + ")",
                                "23.976, 24, 25, 29.97, 30, 50, 59.94, 60 Hz",
                            ),
                            androidx.compose.ui.Modifier.padding(start = com.cinematv.app.ui.theme.Ui.Edge, top = 90.dp),
                        )
                    }
                }
            }
        }
        compose.shoot(name)
        com.cinematv.app.ui.Strings.arabic = false
    }

    @Test fun playbackDetails() = details(false, "83-playback-details")

    @Test fun playbackDetailsArabic() = details(true, "84-playback-details-ar")

    @Test fun controlsEnglish() = shot(false, "20-player")

    @Test fun controlsArabic() = shot(true, "21-player-ar")

    /** Up from Play: the timeline has the highlight (its dot grows, the time above it). */
    @Test fun timeline() = shot(false, "22-player-timeline", keys = listOf(Key.DirectionUp))

    /** The last button at the end, in Arabic (the left): its name ends on the margin. */
    @Test fun lastButtonArabic() = shot(true, "23-player-ar-next", keys = List(3) { Key.DirectionLeft })

    /** The first button at the start: its name starts on the margin, with the subtitles in use. */
    @Test fun firstButton() = shot(false, "24-player-subtitles", keys = List(4) { Key.DirectionLeft })

    /** A film over snow, the first button in Arabic (the right): its name starts on the margin there. */
    @Test fun brightArabic() = shot(true, "25-player-bright-ar", film(true), still = 2, keys = List(4) { Key.DirectionRight })

    /** The same film in English, the highlight on Play. */
    @Test fun bright() = shot(false, "26-player-bright", film(false), still = 2)

    /** An episode ends: Up next, its button highlighted and counting down (the controls hidden). */
    /**
     * Up next keeps one width as its seconds go down: 1.63's grew and shrank with every second of "Next episode in 22s"
     * (the owner, 24 Dec). The button is as wide as at its first second, its figures all one width. Drawn as 1.63 drew
     * it (no widest text), it changes: the check can tell.
     */
    @Test fun upNextKeepsItsWidth() {
        var secs by mutableStateOf(22L)
        val widths = HashMap<String, MutableSet<Int>>()
        compose.activity.setContent {
            CinemaTheme {
                androidx.compose.foundation.layout.Column {
                    for ((tag, steady) in listOf("now" to true, "1.63" to false)) {
                        Box(Modifier.onSizeChanged { widths.getOrPut(tag) { HashSet() } += it.width }) {
                            UpNextCard(
                                episode = Labels.episode(4, 10), name = "Presto Tina-o", picture = null, number = 10,
                                button = t("Next episode in") + " " + Labels.seconds(secs), counting = 0.3f,
                                focus = remember { FocusRequester() }, onPlay = {},
                                buttonWidest = if (steady) t("Next episode in") + " " + Labels.seconds(22) else null,
                            )
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        for (s in listOf(21L, 20L, 19L, 11L, 10L, 9L, 1L)) {
            secs = s
            compose.waitForIdle()
        }
        assertEquals("one width all the way down: ${widths["now"]}", 1, widths["now"]!!.size)
        assertTrue("1.63's changed: ${widths["1.63"]}", widths["1.63"]!!.size > 1)
    }

    @Test fun upNext() = shot(false, "27-up-next", episode(false).copy(positionMs = 2_626_000), controls = false, upNext = true)

    /** The same in Arabic, the next episode without a picture of its own (its number on a tile). */
    @Test fun upNextArabic() = shot(true, "28-up-next-ar", episode(true).copy(positionMs = 2_626_000), controls = false, upNext = true, nextPicture = null)

    /** Up next with the controls open and the timeline highlighted near the end: the time above it clears the card. */
    @Test fun upNextOverControls() = shot(
        false, "29-up-next-controls", episode(false).copy(positionMs = 2_626_000, bufferedMs = 2_640_000), upNext = true, keys = listOf(Key.DirectionUp),
    )
}
