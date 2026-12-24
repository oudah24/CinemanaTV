package com.cinematv.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.ProgressEntry
import com.cinematv.app.ui.Strings
import com.cinematv.app.ui.components.Covers
import com.cinematv.app.ui.components.DialogAction
import com.cinematv.app.ui.components.EmptyState
import com.cinematv.app.ui.components.ErrorState
import com.cinematv.app.ui.components.MediaRow
import com.cinematv.app.ui.components.RoomFollows
import com.cinematv.app.ui.components.RoomLight
import com.cinematv.app.ui.components.SkeletonRows
import com.cinematv.app.ui.components.AppDialog
import com.cinematv.app.ui.components.roomBackground
import com.cinematv.app.ui.screens.ContinueRow
import com.cinematv.app.ui.screens.HeaderInfo
import com.cinematv.app.ui.screens.HeroBackdrop
import com.cinematv.app.ui.screens.HomeHeader
import com.cinematv.app.ui.screens.homeHeaderHeight
import com.cinematv.app.ui.t
import com.cinematv.app.ui.theme.C
import com.cinematv.app.ui.theme.CinemaTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import androidx.compose.ui.test.junit4.createComposeRule

/**
 * The screens less often seen, in English and Arabic: Continue watching (episodes, a film, Up next, part-watched),
 * long titles and titles with no picture, loading, an error and nothing found, and the pop-ups (an update, leaving).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class StatesShots {
    @get:Rule val compose = createComposeRule()

    @Before fun darkRoom() = runBlocking { RoomLight.reset(); Covers.reset() }

    @After fun english() { Strings.arabic = false }

    @Composable
    private fun Page(arabic: Boolean, content: @Composable BoxScope.() -> Unit) {
        val input = LocalInputModeManager.current
        SideEffect { input.requestInputMode(InputMode.Keyboard) }
        CompositionLocalProvider(LocalLayoutDirection provides if (arabic) LayoutDirection.Rtl else LayoutDirection.Ltr) {
            CinemaTheme { Box(Modifier.fillMaxSize().roomBackground()) { content() } }
        }
    }

    // ---------------------------------------------------------------- Continue watching

    private fun continueWatching(arabic: Boolean, name: String) {
        Strings.arabic = arabic
        val now = 1_798_142_400_000L
        fun ep(i: Int, s: Int, e: Int, at: Float, upNext: Boolean = false) = Fake.video(i).let { v ->
            ProgressEntry(
                videoId = "ep${i}x$e", positionMs = (at * 2_700_000).toLong(), durationMs = 2_700_000, updatedAt = now - i * 60_000,
                title = if (arabic) v.arTitle!! else v.enTitle!!, image = Fake.poster(i), seriesId = v.id, season = s, episode = e, upNext = upNext,
            )
        }
        val film = Fake.video(4).let { v ->
            ProgressEntry(videoId = v.id, positionMs = 3_100_000, durationMs = 6_840_000, updatedAt = now - 30 * 60_000,
                title = if (arabic) v.arTitle!! else v.enTitle!!, image = Fake.poster(4))
        }
        val items = listOf(ep(1, 1, 3, 0.4f), film, ep(3, 2, 1, 0f, upNext = true), ep(6, 1, 8, 0.85f), ep(8, 3, 12, 0.1f))
        compose.setContent {
            Page(arabic) {
                Column(Modifier.padding(top = 140.dp)) {
                    ContinueRow(items, ar = arabic, onClick = {})
                    MediaRow(t("Recently added"), Fake.videos(2, 8), arabic, onFocus = {}, onClick = {})
                }
            }
        }
        compose.shoot(name, 2_400)
    }

    @Test fun continueWatchingEnglish() = continueWatching(false, "50-continue-watching")

    @Test fun continueWatchingArabic() = continueWatching(true, "51-continue-watching-ar")

    // ---------------------------------------------------------------- long titles, no picture

    private val longEn = "The Extraordinary Adventures of the Lighthouse Keeper and the Stranger from the Sea"
    private val longAr = "المغامرات الاستثنائية لحارسة المنارة والغريب القادم من البحر البعيد"

    private fun longTitles(arabic: Boolean, name: String) {
        Strings.arabic = arabic
        val hero = Fake.video(5).copy(nb = "95005", enTitle = longEn, arTitle = longAr)
        // no picture at all (Cinemana has none): the card shows the name on its own
        val bare = listOf(
            Fake.video(6).copy(nb = "96006", imgObjUrl = null),
            Fake.video(7).copy(nb = "96007", enTitle = "A", arTitle = "أ", imgObjUrl = null),
            Fake.video(8).copy(nb = "96008", enTitle = longEn, arTitle = longAr, imgObjUrl = null),
        )
        compose.setContent {
            Page(arabic) {
                RoomFollows(remember { mutableStateOf(hero) })
                HeroBackdrop(hero)
                Column {
                    HomeHeader(
                        HeaderInfo(key = "h", video = hero, showId = hero.id, isShow = hero.isSeries, resolved = true),
                        arabic, Modifier.fillMaxWidth().height(homeHeaderHeight()),
                    )
                    MediaRow(t("Featured"), listOf(hero) + bare + Fake.videos(1, 4), arabic, onFocus = {}, onClick = {})
                }
            }
        }
        compose.shoot(name, 2_400)
    }

    @Test fun longTitlesEnglish() = longTitles(false, "52-long-titles")

    @Test fun longTitlesArabic() = longTitles(true, "53-long-titles-ar")

    // ---------------------------------------------------------------- loading, error, nothing found

    private fun states(arabic: Boolean, name: String) {
        Strings.arabic = arabic
        compose.setContent {
            Page(arabic) {
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxHeight().padding(start = 48.dp, top = 40.dp)) { SkeletonRows(3) }
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        Box(Modifier.weight(1f)) {
                            ErrorState(t("Couldn't load Cinemana. Check your connection (the service is only reachable from some networks).")) {}
                        }
                        Box(Modifier.weight(1f).background(C.Surface)) {
                            EmptyState(Icons.Default.Search, t("Nothing found for") + " \u201C${if (arabic) "الأفق" else "horizon"}\u201D", note = t("Keep typing to search"))
                        }
                    }
                }
            }
        }
        compose.shoot(name, 1_600)
    }

    @Test fun statesEnglish() = states(false, "54-states")

    @Test fun statesArabic() = states(true, "55-states-ar")

    // ---------------------------------------------------------------- pop-ups

    @Test fun updateDialog() {
        compose.setContent {
            Page(false) {
                AppDialog(
                    t("Update available"), subtitle = "1.62.175  →  build 181",
                    actions = listOf(DialogAction(t("Install"), Icons.Default.SystemUpdate) {}, DialogAction(t("Later"), Icons.Default.Schedule) {}),
                    body = {
                        Text(t("What's new"), style = MaterialTheme.typography.titleMedium)
                        listOf(
                            "The app's font is now Google Sans, in English and in Arabic",
                            "Subtitles: five fonts to choose from (TV default, Google Sans, Lateef, Alyamama, Cascadia Code)",
                            "Arabic text and Arabic subtitles have more room between lines, so they never touch",
                        ).forEach { Text("•  $it", style = MaterialTheme.typography.bodyMedium) }
                    },
                )
            }
        }
        compose.shoot("56-update-dialog", 1_400)
    }

    @Test fun exitDialogArabic() {
        Strings.arabic = true
        compose.setContent {
            Page(true) {
                AppDialog(
                    t("Exit Cinemana?"),
                    actions = listOf(DialogAction(t("Stay"), Icons.Default.PlayArrow) {}, DialogAction(t("Exit"), Icons.Default.Close) {}),
                )
            }
        }
        compose.shoot("57-exit-dialog-ar", 1_400)
    }
}
