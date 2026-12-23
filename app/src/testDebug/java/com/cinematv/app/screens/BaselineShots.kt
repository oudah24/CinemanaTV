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
import com.cinematv.app.ui.t
import com.cinematv.app.ui.theme.C
import com.cinematv.app.ui.theme.CinemaTheme
import com.cinematv.app.ui.theme.Txt
import com.cinematv.app.ui.theme.Ui
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Pictures of the screens as they are: the starting point of each redesign, and what it's compared with. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class BaselineShots {
    @get:Rule val compose = createComposeRule()

    @After fun english() { Strings.arabic = false }

    @Composable
    private fun Page(arabic: Boolean, content: @Composable () -> Unit) {
        // the remote's mode (keys, not touch): only then can a card take the highlight, as on the TV
        val input = LocalInputModeManager.current
        SideEffect { input.requestInputMode(InputMode.Keyboard) }
        CompositionLocalProvider(LocalLayoutDirection provides if (arabic) LayoutDirection.Rtl else LayoutDirection.Ltr) {
            CinemaTheme { Box(Modifier.fillMaxSize().background(C.Bg)) { content() } }
        }
    }

    /** The highlight on the card named [name] (the first one, if it's in several rows). */
    private fun focus(name: String) {
        compose.settle(300)
        compose.onAllNodes(hasText(name, substring = true) and hasClickAction())[0]
            .performSemanticsAction(SemanticsActions.RequestFocus)
    }

    private fun home(arabic: Boolean, name: String) {
        Strings.arabic = arabic
        val hero = Fake.video(2)
        compose.setContent {
            Page(arabic) {
                HeroBackdrop(hero)
                Column {
                    HomeHeader(
                        HeaderInfo(key = "h", video = hero, showId = hero.id, isShow = false, resolved = true),
                        arabic, Modifier.fillMaxWidth().height(275.dp),
                    )
                    MediaRow(t("Featured"), Fake.videos(0), arabic, onFocus = {}, onClick = {})
                    MediaRow(t("Recently added"), Fake.videos(4), arabic, onFocus = {}, onClick = {})
                }
            }
        }
        focus(if (arabic) "الصمت الأبيض" else "White Silence")
        compose.shoot(name, 3_200)
    }

    @Test fun homeEnglish() = home(false, "01-home-en")

    @Test fun homeArabic() = home(true, "02-home-ar")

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
        compose.shoot("03-row-focus", 3_000)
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
}
