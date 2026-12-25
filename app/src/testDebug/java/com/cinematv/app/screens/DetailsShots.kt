package com.cinematv.app.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cinematv.app.CinemaApp
import com.cinematv.app.data.model.Video
import com.cinematv.app.ui.Strings
import com.cinematv.app.ui.components.RoomLight
import com.cinematv.app.ui.components.roomBackground
import com.cinematv.app.ui.screens.DetailsScreen
import com.cinematv.app.ui.screens.ShowBackdrop
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import com.cinematv.app.ui.theme.CinemaTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.github.takahirom.roborazzi.captureRoboImage

/**
 * A title's page, the real one (DetailsScreen with its own model): the title and its episodes are put in the
 * repository's memory first (as if just loaded), so the page loads them as it does on the TV, without the internet.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class DetailsShots {
    // (the page's pictures take turns forever, and its data arrives after the first frame: no "idle" moment for the
    // usual setContent to wait for; the content is set on the activity, its clock moved by the scene, the window drawn)
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Before fun darkRoom() = runBlocking { RoomLight.reset() }

    @After fun english() { Strings.arabic = false }

    /** Show [i] with two seasons of eight episodes (their pictures: the wide scenes, as episode stills). */
    private fun show(i: Int): Pair<Video, List<Video>> {
        val show = Fake.video(i).copy(kind = "2")
        val names = listOf("Low Tide", "The Signal", "Glass Harbour", "Undertow", "Lanterns", "Salt", "The Keeper", "Landfall")
        val namesAr = listOf("الجزر", "الإشارة", "ميناء الزجاج", "التيار الخفي", "فوانيس", "ملح", "الحارس", "اليابسة")
        val episodes = (1..2).flatMap { season ->
            (1..8).map { e ->
                val k = (season - 1) * 8 + e
                Video(
                    nb = "${show.id}$k", rootSeries = show.id, kind = "2", season = season.toString(), episodeNummer = e.toString(),
                    enTitle = names[e - 1], arTitle = namesAr[e - 1], year = show.year, duration = (2_400 + 60 * k).toString(),
                    imgObjUrl = Fake.backdrop(i + k),
                )
            }
        }
        return show to episodes
    }

    @Composable
    private fun Page(arabic: Boolean, content: @Composable () -> Unit) {
        val input = LocalInputModeManager.current
        SideEffect { input.requestInputMode(InputMode.Keyboard) }
        CompositionLocalProvider(LocalLayoutDirection provides if (arabic) LayoutDirection.Rtl else LayoutDirection.Ltr) {
            CinemaTheme { Box(Modifier.fillMaxSize().roomBackground()) { content() } }
        }
    }

    private fun page(title: Video, episodes: List<Video>, arabic: Boolean, name: String) {
        Strings.arabic = arabic
        CinemaApp.instance.repo.catalog.seedForTests(title, episodes)
        compose.mainClock.autoAdvance = false
        compose.activity.setContent {
            Page(arabic) {
                DetailsScreen(
                    id = title.id, play = { _, _ -> }, openDetails = {}, openPerson = { _, _, _ -> },
                    openTrailer = { _, _, _ -> }, back = {},
                )
            }
        }
        compose.settle(4_000)
        compose.activity.window.decorView.captureRoboImage("build/screens/$name.png")
    }

    @Test fun seriesPage() = show(1).let { (s, eps) -> page(s, eps, false, "10-series-page") }

    @Test fun seriesPageArabic() = show(6).let { (s, eps) -> page(s, eps, true, "11-series-page-ar") }

    @Test fun moviePage() = page(Fake.video(4), emptyList(), false, "12-movie-page")

    /**
     * A title opened for the first time whose sharp pictures come before Cinemana's own small one has loaded (Cinemana's
     * pictures were slow on the owner's TV, 24 Dec): the small one, still underneath while they came, said "a poster
     * alone" when it came, after them, and the page took its shading off the wide picture: hard edges on every title
     * opened from a person's page. The last word on what's behind the page must be the picture on show.
     */
    @Test fun sharpPicturesKeepTheShading() {
        val title = Fake.video(4).copy(nb = "97004")
        val repo = CinemaApp.instance.repo
        repo.catalog.seedForTests(title)
        repo.backdrops.backgrounds.answerForTests = { listOf(Fake.backdrop(4)) }
        try {
            val told = mutableListOf<Boolean>()     // what the picture behind the page told it, in order
            compose.mainClock.autoAdvance = false
            compose.activity.setContent {
                // (the title page's room for a poster alone: DETAILS_POSTER_ROOM)
                Page(false) { ShowBackdrop(title.poster, title.id, false, Modifier.fillMaxSize(), posterRoom = 214.dp, onLook = { told += it }) }
            }
            compose.settle(3_000)
            assertTrue("the picture behind the page said what it is", told.isNotEmpty())
            assertEquals("a wide picture is on show, so the page keeps its shading (told: $told)", false, told.last())
        } finally {
            repo.backdrops.backgrounds.answerForTests = null
        }
    }

    /**
     * The same on the whole page: a sharp picture, shaded into the page (the other renders have posters alone: their
     * titles have no TMDB pictures). White Silence's picture is bright (a sun, snow) in a dark room, so both show: the
     * picture beside the poster's place, and the snow at its near edge faded into the room. (A big picture fades in from
     * the first time it's drawn, and the renders draw only when they take the picture: it's drawn once, its fade let
     * run, then taken.)
     */
    @Test fun sharpPicturePage() {
        val title = Fake.video(2).copy(nb = "97012")
        val repo = CinemaApp.instance.repo
        repo.backdrops.backgrounds.answerForTests = { listOf(Fake.backdrop(2)) }
        try {
            repo.catalog.seedForTests(title)
            compose.mainClock.autoAdvance = false
            compose.activity.setContent {
                Page(false) {
                    DetailsScreen(
                        id = title.id, play = { _, _ -> }, openDetails = {}, openPerson = { _, _, _ -> },
                        openTrailer = { _, _, _ -> }, back = {},
                    )
                }
            }
            // (every clock moves: the screen's, Android's, and the real one, whichever a fade counts by)
            fun letTimePass(ms: Long, sleep: Long) {
                var t = 0L
                while (t < ms) {
                    compose.mainClock.advanceTimeBy(80)
                    org.robolectric.shadows.ShadowLooper.idleMainLooper(80, java.util.concurrent.TimeUnit.MILLISECONDS)
                    Thread.sleep(sleep)
                    t += 80
                }
            }
            letTimePass(4_000, 25)
            java.io.File("build/scratch").mkdirs()
            compose.activity.window.decorView.captureRoboImage("build/scratch/77-first-drawing.png")
            letTimePass(1_200, 80)
            val name = "build/screens/77-title-sharp-picture.png"
            compose.activity.window.decorView.captureRoboImage(name)
            // (the picture just saved, read back: Android's own reading, as the tests are built on Android's library)
            val img: android.graphics.Bitmap = android.graphics.BitmapFactory.decodeFile(name)
            fun light(x0: Double, x1: Double, y0: Double, y1: Double): Double {
                var sum = 0.0
                var n = 0
                for (y in (img.height * y0).toInt() until (img.height * y1).toInt() step 4)
                    for (x in (img.width * x0).toInt() until (img.width * x1).toInt() step 4) {
                        val c = img.getPixel(x, y)
                        sum += 0.299 * android.graphics.Color.red(c) + 0.587 * android.graphics.Color.green(c) + 0.114 * android.graphics.Color.blue(c)
                        n++
                    }
                return sum / n
            }
            val room = light(0.02, 0.10, 0.90, 0.98)     // the page's room, nothing on it
            // beside where a poster alone would stand (it would be the room's colour there): the sky by the sun, little
            // shaded (about 100 on 0–255, by the picture's own pixels and the shading's)
            val sky = light(0.72, 0.78, 0.28, 0.36)
            val edge = light(0.33, 0.37, 0.70, 0.80)     // its near edge, low: the snow, under the page's shading
            assertTrue("the wide picture shows (beside the poster's place ${"%.0f".format(sky)}, the room ${"%.0f".format(room)})", sky > room + 40)
            assertTrue("the picture fades into the room at its edge (snow there ${"%.0f".format(edge)}, the room ${"%.0f".format(room)})", edge < room + 30)
        } finally {
            repo.backdrops.backgrounds.answerForTests = null
        }
    }
}
