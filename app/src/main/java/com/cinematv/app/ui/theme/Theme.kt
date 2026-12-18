package com.cinematv.app.ui.theme

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object C {
    val Bg = Color(0xFF0B0B0F)
    val Surface = Color(0xFF16161D)
    val SurfaceHi = Color(0xFF22222C)
    val Accent = Color(0xFFE50914)
    val Text = Color(0xFFF5F5F7)
    val TextDim = Color(0xFFA7A7B3)
    val TextFaint = Color(0xFF6E6E7A)
    val Focus = Color(0xFFFFFFFF)
    val Gold = Color(0xFFF5C518)
    val Error = Color(0xFFFF6B6B)       // a line that says what went wrong (sign in, updates)
}

/**
 * Design tokens shared by every screen (and the player): spacing, three corner sizes, and the
 * text styles for cards. Sizes are chosen to be read comfortably from the sofa.
 */
object Ui {
    // TV safe area: Fire TV / Android TV ask to keep everything out of the outer 5% (48 x 27 dp).
    val Edge = 48.dp          // side margin of every page, row, grid and the player
    /**
     * Where every page's content starts from the screen's left (right in Arabic): past the side menu's
     * slim strip of icons. A title's page (no menu) lines up with it too.
     */
    val PageStart = 72.dp
    val EdgeTop = 32.dp       // where page titles start
    val EdgeBottom = 28.dp    // nothing lower than this (player buttons, last rows)
    val Gap = 12.dp           // between cards
    val RowGap = 16.dp        // between lines of cards in grids
    val RowSpace = 14.dp      // below each row of cards (Home, show page, person page)
    /** The wide card everywhere (Home rows, grids, search, a title's episodes): about 4½ across the screen. */
    val Wide = 190.dp
    val RadiusS = 8.dp        // badges, small chips
    val RadiusM = 12.dp       // cards, rows, buttons in lists
    val RadiusL = 18.dp       // dialogs, panels
    val ShapeS = RoundedCornerShape(RadiusS)
    val ShapeM = RoundedCornerShape(RadiusM)
    val ShapeL = RoundedCornerShape(RadiusL)
    val Pill = RoundedCornerShape(50)
    val Ring = 2.5.dp          // the white ring around a highlighted card …
    val RingGap = 3.dp         // … and the gap between it and the picture
    /** Every side panel (pages, pickers, quick options, the player): about a third of the screen. */
    val Panel = 360.dp
    /** The thin line between the lines of a list (Settings, panels, pop-ups). */
    val Divider = Color(0x1FFFFFFF)
    val PanelBg = Color(0xF7121218)
    val Scrim = Color(0xB3000000)       // behind pop-ups
    val PanelDim = Color(0x8C000000)    // behind side panels and the open side menu (the page stays visible)
    val PlayerDim = Color(0x6B000000)   // the same in the player, a little lighter (the paused picture stays clear)
}

/**
 * Motion shared by every screen, so everything moves the same way: the white highlight fades in
 * quickly (and in lists of words, slides from one to the next), whatever is highlighted grows with the
 * same soft spring, and pages, panels, pop-ups and messages come in and go out with the same timings.
 */
object Motion {
    /** The white highlight of buttons, chips, rows and menu items fading in and out (ms). */
    const val HIGHLIGHT_MS = 140
    /** Pages, panels, pop-ups and messages coming in (ms). */
    const val IN_MS = 220
    /** … and going away (ms). */
    const val OUT_MS = 160
    /**
     * How a page or a row slides to follow the highlight: Home's rows, the grids, a title's page, panel
     * lists. Quick and smooth, no bounce.
     */
    val Glide: AnimationSpec<Float> = spring(dampingRatio = 1f, stiffness = 650f)
    /**
     * How the white highlight slides from one item to the next in the side menu, Settings' pages and Search's
     * tabs and keys (Netflix): a little quicker than the pages, to keep up with the arrows.
     */
    val Slide: AnimationSpec<Float> = spring(dampingRatio = 1f, stiffness = 820f)
    /** … quicker still on the search keyboard, whose keys are passed over fast. */
    val KeySlide: AnimationSpec<Float> = spring(dampingRatio = 1f, stiffness = 1300f)
    /** Holding an arrow: one step this often (ms), a pace the sliding page keeps up with. */
    const val HELD_STEP_MS = 110L
    /** How a highlighted card, button or circle grows: a soft spring with a hint of bounce. */
    val Grow: AnimationSpec<Float> = spring(dampingRatio = 0.75f, stiffness = 380f)
    /** How much: cards and buttons 5% … */
    const val GROW = 1.05f
    /** … round things (cast photos, round buttons) 10%. */
    const val GROW_ROUND = 1.1f
}

object Txt {
    val cardTitle = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = C.Text, lineHeight = 19.sp)
    val cardMeta = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, color = C.TextDim, lineHeight = 17.sp)
    /** The one line under a Continue watching card or an episode (its number and name). */
    val cardLine = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color(0xFFD8D8E0), lineHeight = 18.sp)
    val badge = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold, lineHeight = 15.sp)
    /** The time at a card's bottom ("15m left", "44m"), at the end of its bar (centred on it). */
    val cardTime = TextStyle(
        fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White, lineHeight = 14.sp,
        lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
            androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center, androidx.compose.ui.text.style.LineHeightStyle.Trim.Both,
        ),
        shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.8f), blurRadius = 6f),
    )
    /** A title's name written on its wide card (when it has no picture with the title on it, nor a logo). */
    val bannerName = TextStyle(
        fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, lineHeight = 19.sp,
        shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.7f), blurRadius = 8f),
    )
    /** The same on a card built from the poster (narrower: smaller). */
    val bannerNameSmall = TextStyle(
        fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White, lineHeight = 17.sp,
        shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.6f), blurRadius = 6f),
    )
    /** A title's name at the top of a page, where its logo goes when it has none (or while it loads). */
    val pageTitle = TextStyle(fontSize = 36.sp, fontWeight = FontWeight.Black, color = C.Text, lineHeight = 40.sp)
    /** Row titles on every page. */
    val rowTitle = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = C.Text, lineHeight = 22.sp)
    /** A line of a list (Settings, panels, pop-ups), a Settings category, a tab. */
    val listLine = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Medium, color = C.Text, lineHeight = 22.sp)
    /** The grey line under a list's line (and under a page's or a panel's title). */
    val listNote = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Normal, color = C.TextDim, lineHeight = 19.sp)
    /** A line's value at its far end ("Normal", "Off"). */
    val listValue = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Normal, color = C.TextDim, lineHeight = 21.sp)
    /** A side panel's or a pop-up's title. */
    val panelTitle = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold, color = C.Text, lineHeight = 30.sp)
    /** A page's title (Settings, Movies, History…). */
    val pageHeading = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.Bold, color = C.Text, lineHeight = 34.sp)
}

private val typography = Typography(
    displaySmall = TextStyle(fontSize = 40.sp, fontWeight = FontWeight.Black, color = C.Text, lineHeight = 46.sp),
    headlineSmall = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, color = C.Text),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = C.Text),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = C.Text),
    bodyLarge = TextStyle(fontSize = 17.sp, color = C.TextDim, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 15.sp, color = C.TextDim, lineHeight = 21.sp),
    labelLarge = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, color = C.TextDim),
)

@Composable
fun CinemaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = C.Accent, onPrimary = Color.White,
            background = C.Bg, onBackground = C.Text,
            surface = C.Surface, onSurface = C.Text,
            surfaceVariant = C.SurfaceHi, onSurfaceVariant = C.TextDim,
        ),
        typography = typography,
        content = content,
    )
}
