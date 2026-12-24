package com.cinematv.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cinematv.app.ui.Strings
import com.cinematv.app.ui.components.MediaRow
import com.cinematv.app.ui.screens.HeaderInfo
import com.cinematv.app.ui.screens.HeroBackdrop
import com.cinematv.app.ui.screens.HomeHeader
import com.cinematv.app.ui.screens.homeHeaderHeight
import com.cinematv.app.ui.components.RoomLight
import com.cinematv.app.ui.components.RoomLit
import com.cinematv.app.ui.components.roomBackground
import kotlinx.coroutines.runBlocking
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.fillMaxHeight
import com.cinematv.app.ui.t
import com.cinematv.app.ui.theme.C
import com.cinematv.app.ui.theme.CinemaTheme
import com.cinematv.app.ui.theme.Txt
import com.cinematv.app.ui.theme.Ui
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Home: its top lit by the title on show (the room's light), the rows with the highlight, in English and Arabic;
 * the type and colours; subtitles in each typeface, and with each edge and the background.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class HomeShots {
    @get:Rule val compose = createComposeRule()

    @Before fun darkRoom() = runBlocking { RoomLight.reset(); com.cinematv.app.ui.components.Covers.reset() }

    @After fun english() { Strings.arabic = false }

    @Composable
    private fun Page(arabic: Boolean, room: Boolean = false, content: @Composable () -> Unit) {
        // the remote's mode (keys, not touch): only then can a card take the highlight, as on the TV
        val input = LocalInputModeManager.current
        SideEffect { input.requestInputMode(InputMode.Keyboard) }
        CompositionLocalProvider(LocalLayoutDirection provides if (arabic) LayoutDirection.Rtl else LayoutDirection.Ltr) {
            CinemaTheme { Box(Modifier.fillMaxSize().then(if (room) Modifier.roomBackground() else Modifier.background(C.Bg))) { content() } }
        }
    }

    /** The highlight on the card named [name] (the first one, if it's in several rows). */
    private fun focus(name: String) {
        compose.settle(300)
        compose.onAllNodes(hasText(name, substring = true) and hasClickAction())[0]
            .performSemanticsAction(SemanticsActions.RequestFocus)
    }

    /** Home's top for title [i] (as HomeSection lays it out), the highlight on its card in the first row. */
    private fun home(i: Int, arabic: Boolean, name: String, arabicTitles: Boolean = arabic, hero: com.cinematv.app.data.model.Video = Fake.video(i)) {
        Strings.arabic = arabic
        compose.setContent {
            Page(arabic, room = true) {
                // lit as Home is: by the highlighted card's own picture
                com.cinematv.app.ui.components.RoomFollows(androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(hero) })
                HeroBackdrop(hero)
                Column {
                    HomeHeader(
                        HeaderInfo(key = "h", video = hero, showId = hero.id, isShow = hero.isSeries, resolved = true),
                        arabicTitles, Modifier.fillMaxWidth().height(homeHeaderHeight()),
                    )
                    MediaRow(t("Featured"), listOf(hero) + Fake.videos(i + 1, 9), arabicTitles, onFocus = {}, onClick = {})
                    MediaRow(t("Recently added"), Fake.videos(i + 4), arabicTitles, onFocus = {}, onClick = {})
                }
            }
        }
        focus(if (arabicTitles) hero.arTitle!! else hero.enTitle!!)
        compose.shoot(name, 3_200)
    }

    @Test fun homeEnglish() = home(2, false, "01-home-en")

    @Test fun homeAnotherTitle() = home(1, false, "02-home-en-another")

    @Test fun homeArabic() = home(4, true, "03-home-ar")

    /** An English page with Arabic titles (Settings → Arabic titles): their stories' full stops at their ends. */
    @Test fun englishPageArabicTitles() = home(6, false, "06-english-page-arabic-titles", arabicTitles = true)

    /** An Arabic page with English titles: "Who Was There?" keeps its "?" at its end. */
    @Test fun arabicPageEnglishTitles() = home(9, true, "07-arabic-page-english-titles", arabicTitles = false, hero = Fake.question())

    @Test fun rowFocus() {
        compose.setContent {
            Page(false) {
                Column(Modifier.padding(top = 70.dp)) {
                    MediaRow(t("Featured"), Fake.videos(3), false, onFocus = {}, onClick = {})
                    MediaRow(t("Recently added"), Fake.videos(6), false, onFocus = {}, onClick = {})
                }
            }
        }
        focus("Red Season")
        compose.shoot("04-row-focus", 3_000)
    }

    /** Today's colours and type, side by side: what the new design language is measured against. */
    @Test fun tokens() {
        compose.setContent {
            Page(false) {
                Column(Modifier.padding(Ui.Edge), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        listOf(C.Bg, C.Surface, C.SurfaceHi, C.Accent, C.Text, C.TextDim, C.TextFaint, C.Gold).forEach {
                            Box(Modifier.size(width = 90.dp, height = 56.dp).background(it))
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    val styles: List<Pair<String, TextStyle>> = listOf(
                        "pageTitle" to Txt.pageTitle, "pageHeading" to Txt.pageHeading, "panelTitle" to Txt.panelTitle,
                        "rowTitle" to Txt.rowTitle, "listLine" to Txt.listLine, "cardTitle" to Txt.cardTitle,
                        "cardMeta" to Txt.cardMeta, "listNote" to Txt.listNote, "badge" to Txt.badge,
                    )
                    styles.forEach { (n, st) ->
                        Row {
                            Text(n, style = Txt.listNote, modifier = Modifier.width(150.dp))
                            Text("The Long Horizon  ·  الأفق البعيد  ·  2024  ·  1h 54m", style = st.copy(color = if (n == "badge") Color.White else st.color))
                        }
                    }
                }
            }
        }
        compose.shoot("00-tokens", 600)
    }

    /**
     * The room follows the highlighted card along a row, on one Home (the highlight moving one card, then five
     * quickly): each time it takes the highlighted card's own picture's light, once the top shows its title.
     * (Until 1.58 it kept the first title's light; until 1.60 it came from Cinemana's poster, which Home doesn't
     * show, downloaded for each title.)
     */
    @Test fun roomFollowsTheCards() {
        val shown = androidx.compose.runtime.mutableStateOf<com.cinematv.app.data.model.Video?>(null)
        compose.setContent {
            Page(false, room = true) {
                com.cinematv.app.ui.components.RoomFollows(shown)
                Column(Modifier.padding(top = 300.dp)) {
                    MediaRow(t("Featured"), Fake.videos(2, 8), false, onFocus = { v -> shown.value = v }, onClick = {})
                }
            }
        }
        val covers = com.cinematv.app.ui.components.Covers
        fun lightOfCover() = RoomLight.lit(com.cinematv.app.ui.components.ArtTone.cached(covers.focused.value!!.picture))
        focus("White Silence")
        compose.settle(3_000)
        val first = RoomLight.color
        org.junit.Assert.assertEquals("the highlighted card's picture", shown.value!!.showId, covers.focused.value!!.showId)
        org.junit.Assert.assertNotEquals("lit", com.cinematv.app.ui.theme.C.Bg, first)
        org.junit.Assert.assertEquals("its own light", lightOfCover(), first)
        compose.press(androidx.compose.ui.input.key.Key.DirectionRight)
        compose.settle(3_000)
        org.junit.Assert.assertEquals("one card on: its picture", shown.value!!.showId, covers.focused.value!!.showId)
        org.junit.Assert.assertEquals("one card on: its light", lightOfCover(), RoomLight.color)
        org.junit.Assert.assertNotEquals("not the first card's", first, RoomLight.color)
        compose.press(androidx.compose.ui.input.key.Key.DirectionRight, times = 5)
        compose.settle(3_000)
        org.junit.Assert.assertEquals("five more: its picture", shown.value!!.showId, covers.focused.value!!.showId)
        org.junit.Assert.assertEquals("five more: its light", lightOfCover(), RoomLight.color)
        compose.shoot("08-room-follows-the-cards", 200)
    }

    /** Subtitles at the default settings (24 sp, semi-bold, lines 1.25 apart, a soft shadow) in each typeface. */
    @Test fun subtitles() {
        val base = com.cinematv.app.data.repo.AppSettings()
        compose.setContent {
            Page(false) {
                coil.compose.AsyncImage(
                    model = Fake.backdrop(7), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                )
                Column(Modifier.fillMaxSize().padding(vertical = 14.dp), verticalArrangement = Arrangement.SpaceEvenly) {
                    com.cinematv.app.ui.components.SubtitleChoices.fontKeys.forEach { key ->
                        Box(Modifier.fillMaxWidth()) {
                            Text(
                                com.cinematv.app.ui.components.SubtitleChoices.font(key), Modifier.align(Alignment.CenterStart).padding(start = 24.dp),
                                color = Color.White, fontSize = 14.sp,
                            )
                            com.cinematv.app.ui.components.SubtitleText(
                                "Where were you last night?\nأين كنت الليلة الماضية؟", base.copy(subFont = key), Modifier.align(Alignment.Center),
                            )
                        }
                    }
                }
            }
        }
        compose.shoot("05-subtitles", 1_600)
    }

    /** Each edge, and the background behind each line, over a bright picture (the hardest for white words). */
    @Test fun subtitleEdges() {
        val base = com.cinematv.app.data.repo.AppSettings()
        val looks = com.cinematv.app.ui.components.SubtitleChoices.edgeKeys.map { base.copy(subEdge = it) } +
            base.copy(subEdge = "none", subBgOpacity = 0.6f)
        compose.setContent {
            Page(false) {
                coil.compose.AsyncImage(
                    model = Fake.backdrop(2), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                )
                Column(Modifier.fillMaxSize().padding(vertical = 10.dp), verticalArrangement = Arrangement.SpaceEvenly) {
                    looks.chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth()) {
                            pair.forEach { look ->
                                Box(Modifier.weight(1f).height(150.dp)) {
                                    Text(
                                        com.cinematv.app.ui.components.SubtitleChoices.edge(look.subEdge) +
                                            (if (look.subBgOpacity > 0f) " · " + t("Background") + " 60%" else ""),
                                        Modifier.align(Alignment.TopCenter).padding(top = 6.dp), color = Color.Black, fontSize = 13.sp,
                                    )
                                    com.cinematv.app.ui.components.SubtitleText(
                                        "Where were you last night?\nأين كنت الليلة الماضية؟", look, Modifier.align(Alignment.BottomCenter),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        compose.shoot("09-subtitle-edges", 1_600)
    }

    /**
     * Arabic subtitles at the edges of the settings (the owner watches with Arabic subtitles: "make sure it always
     * looks good"): two lines as usual; written with vowel marks; Line spacing ×2.0 and ×0.9; the largest size; Lateef.
     */
    @Test fun subtitlesArabic() {
        val base = com.cinematv.app.data.repo.AppSettings()
        val plain = "أين كنت الليلة الماضية؟\nكنت في المنزل طوال الليل."
        val marked = "أَيْنَ كُنْتَ اللَّيْلَةَ الْمَاضِيَةَ؟\nفِي الْمَنْزِلِ طَوَالَ اللَّيْلِ."
        val looks = listOf(
            Triple("As usual", plain, base),
            Triple("Vowel marks · background 60%", marked, base.copy(subBgOpacity = 0.6f)),
            Triple("Line spacing ×2.0 · background 60%", plain, base.copy(subLineSpacing = 2.0f, subBgOpacity = 0.6f)),
            Triple("Line spacing ×0.9 · outline and shadow", plain, base.copy(subLineSpacing = 0.9f, subEdge = "outline_shadow")),
            Triple("Size 140% · outline · background 80%", plain, base.copy(subtitleScale = 1.4f, subEdge = "outline", subBgOpacity = 0.8f)),
            Triple("Lateef · background 60%", plain, base.copy(subFont = "lateef", subBgOpacity = 0.6f)),
        )
        compose.setContent {
            Page(false) {
                coil.compose.AsyncImage(
                    model = Fake.backdrop(2), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                )
                Column(Modifier.fillMaxSize()) {
                    looks.chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth().weight(1f)) {
                            pair.forEach { (label, text, look) ->
                                Box(Modifier.weight(1f).fillMaxHeight()) {
                                    Text(label, Modifier.align(Alignment.TopCenter).padding(top = 4.dp), color = Color.Black, fontSize = 12.sp)
                                    com.cinematv.app.ui.components.SubtitleText(text, look, Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
        compose.shoot("36-subtitles-arabic", 1_600)
    }
}
