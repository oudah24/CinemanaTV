package com.cinematv.app.screens

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.cinematv.app.data.model.Video
import com.github.takahirom.roborazzi.captureRoboImage
import org.robolectric.shadows.ShadowLooper

/**
 * The screens' shared parts: made-up titles with made-up artwork (app/src/testDebug/resources/art: generated
 * scenes, invented names), and a way to let a screen settle before its picture is taken.
 *
 * The pictures are genuine renders of the app's own composables by Robolectric's native graphics (Android's
 * Skia) at a TV's 1920×1080 (960×540 dp, xhdpi). They are not the TV: fonts, the text reader and the
 * TMDB pictures differ (none of TMDB here: titles show their own poster, as when TMDB has none).
 */
object Fake {
    private data class T(val en: String, val ar: String, val art: String, val year: String, val stars: String, val series: Boolean)

    private val all = listOf(
        T("The Long Horizon", "الأفق البعيد", "horizon", "2024", "7.9", false),
        T("Neon Tide", "مدّ النيون", "neon", "2025", "7.2", true),
        T("White Silence", "الصمت الأبيض", "arctic", "2023", "8.1", false),
        T("Roots", "جذور", "forest", "2025", "6.8", true),
        T("Red Season", "الموسم الأحمر", "crimson", "2022", "7.5", false),
        T("Afterglow", "وهج الغروب", "teal", "2024", "7.0", false),
        T("The Violet Hour", "الساعة البنفسجية", "violet", "2025", "8.4", true),
        T("Deep Current", "التيار العميق", "ocean", "2021", "6.9", false),
        T("Embers", "جمر", "ember", "2025", "7.7", true),
        T("Grey Matter", "المادة الرمادية", "mono", "2023", "7.3", false),
    )

    const val STORY_EN = "A lighthouse keeper on a remote coast finds a stranger washed ashore, and with him a map " +
        "to a place that shouldn't exist. As a storm closes in, she has to decide who to trust."
    const val STORY_AR = "تعثر حارسة منارة على ساحل ناءٍ على غريب جرفته الأمواج، ومعه خريطة لمكان لا ينبغي أن يكون " +
        "موجوداً. ومع اقتراب العاصفة، عليها أن تقرر بمن تثق."

    private fun file(name: String): String = Fake::class.java.classLoader!!.getResource("art/$name")!!.toString()

    /**
     * A poster with hard light and dark (a lit doorway in a dark wall, its name written on it): where a poster's colours
     * stretched from a tiny copy showed as bands and blotches (1.63 on the TV).
     */
    fun doorway(): String = file("x01-doorway.jpg")

    /** Title [i]'s poster (2:3, its name written on it) and backdrop (16:9, no words): files on disk. */
    fun poster(i: Int): String = file("p%02d-%s.jpg".format(i % all.size + 1, all[i % all.size].art))
    fun backdrop(i: Int): String = file("b%02d-%s.jpg".format(i % all.size + 1, all[i % all.size].art))

    fun video(i: Int): Video {
        val t = all[i % all.size]
        return Video(
            nb = (90_000 + i).toString(), enTitle = t.en, arTitle = t.ar, year = t.year, stars = t.stars,
            kind = if (t.series) "2" else "1", imgObjUrl = poster(i), enContent = STORY_EN, arContent = STORY_AR,
            duration = "6840",
        )
    }

    fun videos(from: Int = 0, n: Int = 10) = (from until from + n).map { video(it) }

    /** A title whose name ends with a question mark (in an Arabic page, the "?" must stay at its end). */
    fun question() = video(9).copy(nb = "99999", enTitle = "Who Was There?", arTitle = "من كان هناك؟")
}

/**
 * Lets a screen settle: the screen's own clock moves on ([ms] of animations and delays), while the pictures
 * load on their real threads. The clock doesn't run on its own (a running animation never "ends" a wait).
 */
fun ComposeContentTestRule.settle(ms: Long = 2_400) {
    mainClock.autoAdvance = false
    var t = 0L
    while (t < ms) {
        mainClock.advanceTimeBy(80)
        ShadowLooper.idleMainLooper()
        Thread.sleep(25)
        t += 80
    }
}

/** A key on the remote (the app is then in "keys" mode: the highlight shows). */
@OptIn(ExperimentalTestApi::class)
fun ComposeContentTestRule.press(key: Key, times: Int = 1) {
    repeat(times) {
        onRoot().performKeyInput { pressKey(key) }
        settle(160)
    }
}

/** The picture: app/build/screens/[name].png. */
fun ComposeContentTestRule.shoot(name: String, ms: Long = 2_400) {
    settle(ms)
    onRoot().captureRoboImage("build/screens/$name.png")
}
