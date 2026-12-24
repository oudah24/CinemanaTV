package com.cinematv.app.ui.theme

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.cinematv.app.R
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The app's one typeface, Google Sans (since 1.62; IBM Plex Sans Arabic before), for both scripts: its Latin and its
 * Arabic were drawn together, so an English title on an Arabic page, or the reverse, reads as one voice; and the app
 * looks the same on every TV (Android TV and Fire TV have different system fonts). Google's own, open since December
 * 2025: SIL Open Font License 1.1, no reserved names; "Google Sans" is Google's trademark, so the file is the
 * original, unchanged (assets/licenses). One variable font, its four weights set from it (Black and ExtraBold use
 * Bold), which Android 8 and later can do; older TVs, which can't, keep the TV's own font (as before 1.54).
 */
val AppFont: FontFamily = if (android.os.Build.VERSION.SDK_INT >= 26) FontFamily(
    googleSans(FontWeight.Normal), googleSans(FontWeight.Medium), googleSans(FontWeight.SemiBold), googleSans(FontWeight.Bold),
) else FontFamily.Default

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun googleSans(w: FontWeight) =
    Font(R.font.google_sans, w, variationSettings = androidx.compose.ui.text.font.FontVariation.Settings(androidx.compose.ui.text.font.FontVariation.weight(w.weight)))

/** Text with Arabic letters (Arabic, Persian, Kurdish, Urdu: the Arabic blocks). */
fun hasArabic(text: CharSequence): Boolean = text.any { c ->
    c in '\u0600'..'\u06FF' || c in '\u0750'..'\u077F' || c in '\u08A0'..'\u08FF' || c in '\uFB50'..'\uFDFF' || c in '\uFE70'..'\uFEFF'
}

/**
 * Arabic letters reach higher and lower than Latin ones: in Google Sans from the top of an alef to the bottom of a
 * yeh is about 1.5 times the size (1.56 semi-bold), against 1.13 for English (measured from the font: HarfBuzz,
 * real sentences). Line spacing set for English lets two lines of Arabic touch (the owner, 24 Dec 09:43, on the
 * story and the subtitles). Lines with Arabic get at least this much of the size from one to the next (a fifth of the
 * size clear between regular lines, an eighth between semi-bold ones, at their tallest and deepest letters).
 */
const val ARABIC_LINE = 1.7f

/** With its vowel marks written (tashkeel), Arabic reaches higher still (a shadda with a fatha: 1.3 of the size). */
const val ARABIC_MARKED_LINE = 2.0f

/**
 * Arabic written with its vowel marks (tashkeel, Quranic marks: at least two, and one for every ten letters or more),
 * whose stacked marks reach higher. A stray mark (an alef's tanween, as in موجوداً) is how most text is written and
 * leaves Arabic's usual reach.
 */
fun hasArabicMarks(text: CharSequence): Boolean {
    var marks = 0
    var letters = 0
    for (c in text) {
        if (c in '\u064B'..'\u065F' || c == '\u0670' || c in '\u06D6'..'\u06ED') marks++
        else if (c in '\u0620'..'\u064A' || c in '\u066E'..'\u06D3') letters++
    }
    return marks >= 2 && marks * 10 >= letters
}

/** This style, with room between its lines for [text] when it has Arabic ([ARABIC_LINE]); English keeps its own. */
fun TextStyle.linesFor(text: CharSequence): TextStyle {
    if (!fontSize.isSp || !hasArabic(text)) return this
    val need = fontSize.value * (if (hasArabicMarks(text)) ARABIC_MARKED_LINE else ARABIC_LINE)
    return if (lineHeight.isSp && lineHeight.value >= need) this else copy(lineHeight = need.sp)
}

object C {
    // A neutral black: the colour in the room comes from the titles themselves (see the pages' light).
    val Bg = Color(0xFF0B0B0D)
    val Surface = Color(0xFF17171A)
    val SurfaceHi = Color(0xFF232327)
    /** Cinemana's red, the icon's own (not a borrowed one): the brand, how much was watched, switches that are on. */
    val Accent = Color(0xFFDC2026)
    // Words: a warm white (paper, not screen-blue), and two quieter greys of the same warmth.
    val Text = Color(0xFFF4F3F1)
    val TextDim = Color(0xFFAAA8AD)
    val TextFaint = Color(0xFF6F6E74)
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
    val Ring = 2.dp            // the white ring around a highlighted card (thin: the card's light does the rest) …
    val RingGap = 3.dp         // … and the gap between it and the picture
    /**
     * The side panels (pickers, a card's menu, About, the player's) are as wide as their lines need to show in full,
     * never narrower than [PanelMin] nor wider than [PanelMax] (since 1.62; before, all [Panel] wide, with a wide
     * empty band beside short lines: "just as wide as the content in them … logical maximum and minimum widths",
     * the owner, 24 Dec 08:53). [Panel]: what a long list wants (a show's episodes) and the width when a panel's
     * content can't say.
     */
    val Panel = 360.dp
    val PanelMin = 260.dp
    val PanelMax = 400.dp
    /**
     * The side panels and the open side menu float clear of the screen's edges by this much (above, below and on
     * their side), with rounded corners ([PanelShape]), as Fire TV's own menus do (before 1.62 they covered the
     * whole side, edge to edge: "more elegant that way", the owner, 24 Dec).
     */
    val PanelInset = 16.dp
    val PanelCorner = 24.dp
    val PanelShape = RoundedCornerShape(PanelCorner)
    /** The thin line between the lines of a list (Settings, panels, pop-ups). */
    val Divider = Color(0x1FFFFFFF)
    /**
     * The panels' colour (side panels, the open side menu, pop-ups), by [PanelLook]: the 1.62 look, a dark grey a
     * step above the dimmed page so a floating panel's rounded edge shows (1.61 and before: 0xF7121218).
     */
    val PanelBg: Color get() = PanelLook.bg()
    /** The thin light edge around a floating panel (null: none), by [PanelLook]. */
    val PanelEdge: Color? get() = PanelLook.edge()
    val Scrim = Color(0xB3000000)       // behind pop-ups
    /** Behind side panels and the open side menu (the page stays visible), by [PanelLook]. */
    val PanelDim: Color get() = PanelLook.dim()
    val PlayerDim = Color(0x6B000000)   // the same in the player, a little lighter (the paused picture stays clear)
    /**
     * How far in the dark a card sits while another has the highlight: the highlighted one is lit (with its thin
     * ring and its lift), so it reads at a glance from the sofa without a heavy frame.
     */
    const val IdleDim = 0.2f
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
    val cardTitle = TextStyle(fontFamily = AppFont, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = C.Text, lineHeight = 19.sp)
    val cardMeta = TextStyle(fontFamily = AppFont, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = C.TextDim, lineHeight = 17.sp)
    /** The one line under a Continue watching card or an episode (its number and name). */
    val cardLine = TextStyle(fontFamily = AppFont, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color(0xFFD8D8E0), lineHeight = 18.sp)
    val badge = TextStyle(fontFamily = AppFont, fontSize = 12.sp, fontWeight = FontWeight.Bold, lineHeight = 15.sp)
    /** The time at a card's bottom ("15m left", "44m"), at the end of its bar (centred on it). */
    val cardTime = TextStyle(
        fontFamily = AppFont, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White, lineHeight = 14.sp,
        lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
            androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center, androidx.compose.ui.text.style.LineHeightStyle.Trim.Both,
        ),
        shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.8f), blurRadius = 6f),
    )
    /** A title's name written on its wide card (when it has no picture with the title on it, nor a logo). */
    val bannerName = TextStyle(
        fontFamily = AppFont, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, lineHeight = 19.sp, letterSpacing = (-0.15).sp,
        shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.7f), blurRadius = 8f),
    )
    /** The same on a card built from the poster (narrower: smaller). */
    val bannerNameSmall = TextStyle(
        fontFamily = AppFont, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White, lineHeight = 17.sp, letterSpacing = (-0.1).sp,
        shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.6f), blurRadius = 6f),
    )
    /** A title's name at the top of a page, where its logo goes when it has none (or while it loads). */
    val pageTitle = TextStyle(fontFamily = AppFont, fontSize = 36.sp, fontWeight = FontWeight.Bold, color = C.Text, lineHeight = 42.sp, letterSpacing = (-0.3).sp)
    /** Row titles on every page. */
    val rowTitle = TextStyle(fontFamily = AppFont, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = C.Text, lineHeight = 22.sp)
    /** A line of a list (Settings, panels, pop-ups), a Settings category, a tab. */
    val listLine = TextStyle(fontFamily = AppFont, fontSize = 17.sp, fontWeight = FontWeight.Medium, color = C.Text, lineHeight = 22.sp)
    /** The grey line under a list's line (and under a page's or a panel's title). */
    val listNote = TextStyle(fontFamily = AppFont, fontSize = 14.sp, fontWeight = FontWeight.Normal, color = C.TextDim, lineHeight = 19.sp)
    /** A line's value at its far end ("Normal", "Off"). */
    val listValue = TextStyle(fontFamily = AppFont, fontSize = 16.sp, fontWeight = FontWeight.Normal, color = C.TextDim, lineHeight = 21.sp)
    /** A side panel's or a pop-up's title. */
    val panelTitle = TextStyle(fontFamily = AppFont, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = C.Text, lineHeight = 30.sp)
    /** A page's title (Settings, Movies, History…). */
    val pageHeading = TextStyle(fontFamily = AppFont, fontSize = 28.sp, fontWeight = FontWeight.Bold, color = C.Text, lineHeight = 34.sp)
}

/**
 * Material's styles, all in the app's typeface, each with its own line height (set for the lines' rhythm, not the
 * font's own spacing: kept as they were with Plex, whose natural lines were 1.5 times the size).
 */
private val typography = Typography().let { d ->
    fun TextStyle.appFont() = copy(fontFamily = AppFont)
    Typography(
        displayLarge = d.displayLarge.appFont(), displayMedium = d.displayMedium.appFont(),
        displaySmall = TextStyle(fontFamily = AppFont, fontSize = 40.sp, fontWeight = FontWeight.Bold, color = C.Text, lineHeight = 46.sp, letterSpacing = (-0.4).sp),
        headlineLarge = d.headlineLarge.appFont(), headlineMedium = d.headlineMedium.appFont(),
        headlineSmall = TextStyle(fontFamily = AppFont, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = C.Text, lineHeight = 32.sp),
        titleLarge = TextStyle(fontFamily = AppFont, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = C.Text, lineHeight = 26.sp),
        titleMedium = TextStyle(fontFamily = AppFont, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = C.Text, lineHeight = 22.sp),
        titleSmall = d.titleSmall.appFont(),
        bodyLarge = TextStyle(fontFamily = AppFont, fontSize = 17.sp, color = C.TextDim, lineHeight = 25.sp),
        bodyMedium = TextStyle(fontFamily = AppFont, fontSize = 15.sp, color = C.TextDim, lineHeight = 22.sp),
        bodySmall = d.bodySmall.appFont(),
        labelLarge = TextStyle(fontFamily = AppFont, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 20.sp),
        labelMedium = TextStyle(fontFamily = AppFont, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = C.TextDim, lineHeight = 17.sp),
        labelSmall = d.labelSmall.appFont(),
    )
}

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

/**
 * How the panels look (24 Dec, the owner: "think if there is a better way to present the panels, modernize it, maybe
 * with more opacity or darker background"): the look 1.62 brought, and two to choose from, drawn side by side in the
 * screens (70–75) before one is kept. Real frosted glass (the page blurred behind) needs Android 12; the owner's TV
 * has Android 9, so none of them blurs.
 */
object PanelLook {
    enum class Style {
        /** 1.62: a dark grey (#1E1E23, 97 %) over the page darkened by 55 %. */
        GREY,
        /** Deep: near black, solid, a hairline of light around it, the page darkened by 70 %. */
        DEEP,
        /** Tinted: the page's own colour (the room's), a step lighter, a hairline of light, the page darkened by 55 %. */
        TINTED,
    }

    private val chosen = androidx.compose.runtime.mutableStateOf(Style.GREY)
    var style: Style
        get() = chosen.value
        set(v) { chosen.value = v }

    fun bg(): Color = when (style) {
        Style.GREY -> Color(0xF71E1E23)
        Style.DEEP -> Color(0xFF111114)
        Style.TINTED -> com.cinematv.app.ui.components.RoomLight.panel()
    }

    fun edge(): Color? = when (style) {
        Style.GREY -> null
        Style.DEEP -> Color(0x1AFFFFFF)
        Style.TINTED -> Color(0x17FFFFFF)
    }

    fun dim(): Color = when (style) {
        Style.GREY, Style.TINTED -> Color(0x8C000000)
        Style.DEEP -> Color(0xB3000000)
    }
}
