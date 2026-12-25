package com.cinematv.app.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cinematv.app.ui.t

/**
 * The subtitle style's values, written one way in Settings and in the player, with every value each
 * line can show (so the ‹ value › arrows of the lines sit one under the other: see [OptionRow]).
 * Numbers are kept left-to-right in Arabic text.
 */
object SubtitleChoices {
    private fun n(s: String) = "\u2066$s\u2069"

    fun size(scale: Float) = n("${Math.round(scale * 100)}%")
    fun sizes() = (50..140 step 5).map { n("$it%") }

    fun background(opacity: Float) = if (opacity <= 0f) t("Off") else n("${Math.round(opacity * 100)}%")
    fun backgrounds() = listOf(t("Off")) + (10..100 step 10).map { n("$it%") }

    fun spacing(v: Float) = n("×%.2f".format(java.util.Locale.US, v))
    /** Line spacing's steps ([com.cinematv.app.data.repo.LINE_SPACING_MIN] to its max, a twentieth each): each moves the lines. */
    fun spacingSteps(): List<Float> = (Math.round(com.cinematv.app.data.repo.LINE_SPACING_MIN * 100)..Math.round(com.cinematv.app.data.repo.LINE_SPACING_MAX * 100) step 5).map { it / 100f }
    fun spacings() = spacingSteps().map { spacing(it) }

    fun position(lift: Float): String {
        val pct = Math.round(lift * 100)
        return when { pct == 0 -> t("Default"); pct > 0 -> n("↑ $pct%"); else -> n("↓ ${-pct}%") }
    }
    fun positions() = listOf(t("Default"), n("↑ 50%"), n("↓ 6%"))

    /**
     * The subtitles' typeface, in the owner's order (24 Dec): the TV's own ("tv", as before 1.54), the app's own
     * (Google Sans, "default"), Lateef (SIL's Naskh), Alyamama (Mestaratype's) and Cascadia Code (Microsoft's,
     * fixed-width), each with Arabic and Latin of its own; all SIL Open Font License, the files unchanged
     * (assets/licenses). Google Sans and Cascadia Code keep their names in Arabic too.
     */
    val fontKeys = listOf("tv", "default", "lateef", "alyamama", "cascadia")
    fun font(key: String) = when (key) {
        "tv" -> t("TV default")
        "lateef" -> t("Lateef")
        "alyamama" -> t("Alyamama")
        "cascadia" -> "Cascadia Code"
        else -> "Google Sans"
    }
    fun fonts() = fontKeys.map { font(it) }
    private fun fontIndex(key: String) = fontKeys.indexOf(key).let { if (it < 0) 1 else it }
    fun nextFont(key: String, d: Int): String = fontKeys[stepRound(fontIndex(key), d, fontKeys.size)]
    fun fontFamily(key: String): FontFamily = when (key) {
        "tv" -> FontFamily.Default
        "lateef" -> lateef
        "alyamama" -> alyamama
        "cascadia" -> cascadia
        else -> com.cinematv.app.ui.theme.AppFont
    }
    /**
     * How much larger a typeface is set so its letters look the size the others' do at the same Text size: Lateef's
     * are drawn small in their em (its Arabic letters about 3/4 of Google Sans's, its Latin 2/3), the rest alike.
     */
    fun sizeFactor(key: String) = if (key == "lateef") 1.3f else 1f

    /** How far a typeface's letters reach above and below their line, as parts of its size. */
    class Reach(val top: Float, val bottom: Float) {
        val span get() = top + bottom
    }

    /**
     * Each typeface's reach, semi-bold, as parts of its own size, measured from the font files with HarfBuzz on real
     * subtitle sentences (the tallest letter, the deepest): Arabic as usually written, Arabic with its vowel marks
     * (a shadda with a fatha stands highest), and Latin (to the top of b, d, l: accents and capitals are lower than
     * the Arabic). The TV's own: Android's Arabic (Noto Naskh Arabic UI, bold) and Roboto.
     */
    private fun reaches(key: String) = when (key) {
        //                     Arabic          with marks      Latin
        "tv" -> floatArrayOf(0.93f, 0.29f, 1.13f, 0.31f, 0.80f, 0.23f)
        "lateef" -> floatArrayOf(0.77f, 0.41f, 0.97f, 0.51f, 0.58f, 0.19f)
        "alyamama" -> floatArrayOf(0.81f, 0.48f, 1.07f, 0.48f, 0.71f, 0.24f)
        "cascadia" -> floatArrayOf(0.97f, 0.40f, 1.09f, 0.48f, 0.80f, 0.24f)
        else -> floatArrayOf(1.02f, 0.55f, 1.33f, 0.55f, 0.80f, 0.24f)     // Google Sans
    }

    /** How far the letters of [text] reach in typeface [key]: its Arabic's, its Latin's, or both's for a line with both. */
    fun reach(key: String, text: CharSequence): Reach {
        val r = reaches(key)
        val arabic = com.cinematv.app.ui.theme.hasArabic(text)
        val latin = !arabic || text.any { (it.isLetterOrDigit() && it.code < 0x0250) }
        var top = 0f
        var bottom = 0f
        if (arabic) {
            val marked = com.cinematv.app.ui.theme.hasArabicMarks(text)
            top = if (marked) r[2] else r[0]
            bottom = if (marked) r[3] else r[1]
        }
        if (latin) { top = maxOf(top, r[4]); bottom = maxOf(bottom, r[5]) }
        return Reach(top, bottom)
    }

    /**
     * From one line of [text] to the next, as parts of the size, for Line spacing [spacing] (×1.15 to ×2.0, ×1.25 as
     * usual). Lines with Arabic: as far as the letters reach, then an eighth of the size clear at ×1.25, more or
     * less by each step, but never less than a thirtieth: at any setting two lines never touch (Google Sans's Arabic
     * at ×1.25: 1.69 of the size; with vowel marks 2.0). The thirtieth is ×1.15's: the setting starts there, since
     * every step below it was the same (the owner, 25 Dec). Latin only: as the setting says (never touching).
     */
    fun lineSpacing(key: String, text: CharSequence, spacing: Float): Float {
        val span = reach(key, text).span
        return if (com.cinematv.app.ui.theme.hasArabic(text)) span + maxOf(0.03f, 0.12f + (spacing - 1.25f))
        else maxOf(spacing, span + 0.03f)
    }
    // (one weight each: subtitles are semi-bold)
    private val lateef by lazy { FontFamily(Font(com.cinematv.app.R.font.lateef_semibold, FontWeight.SemiBold)) }
    private val alyamama by lazy { FontFamily(semiBold(com.cinematv.app.R.font.alyamama)) }
    private val cascadia by lazy { FontFamily(semiBold(com.cinematv.app.R.font.cascadia_code)) }
    @OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
    private fun semiBold(id: Int) = Font(id, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600)))

    /**
     * How the letters stand out from the picture (the owner, 24 Dec: "a sharper shadow … or other options … the
     * common styles of subtitles … doesn't need to include all of them"): the soft shadow of before, an outline with
     * a sharp shadow (broadcast TV and DVDs), an outline alone, a sharp shadow alone, or nothing (with a background).
     */
    val edgeKeys = listOf("soft", "outline_shadow", "outline", "sharp", "none")
    fun edge(key: String) = when (key) {
        "outline_shadow" -> t("Outline and shadow")
        "outline" -> t("Outline")
        "sharp" -> t("Sharp shadow")
        "none" -> t("None")
        else -> t("Soft shadow")
    }
    fun edges() = edgeKeys.map { edge(it) }
    fun nextEdge(key: String, d: Int): String = edgeKeys[stepRound(edgeKeys.indexOf(key).coerceAtLeast(0), d, edgeKeys.size)]

    val colourKeys = listOf("white", "yellow", "cyan")
    fun colour(key: String) = when (key) { "yellow" -> t("Yellow"); "cyan" -> t("Cyan"); else -> t("White") }
    fun colours() = colourKeys.map { colour(it) }

    /** The subtitles moved for one title (the player's "Timing"), half a second at a time. */
    fun timing(delayMs: Long) = when {
        delayMs == 0L -> t("As in the file")
        delayMs > 0 -> n("%.1f".format(java.util.Locale.US, delayMs / 1000f)) + " " + t("s later")
        else -> n("%.1f".format(java.util.Locale.US, -delayMs / 1000f)) + " " + t("s earlier")
    }
    fun timings() = listOf(timing(0), timing(9_500), timing(-9_500))
}

/** The subtitles' colour. */
fun subtitleColour(key: String) = when (key) { "yellow" -> Color(0xFFFFE14D); "cyan" -> Color(0xFF7FE7FF); else -> Color.White }

/**
 * The subtitles' words as the player shows them (and Settings' preview, [scale] its size to the TV's): the chosen
 * typeface, size, colour, line spacing and edge ([SubtitleChoices.edge]); with a background, a box behind each line,
 * as wide as that line, as on YouTube, Netflix and broadcast TV (before 1.62: one box around all the lines; the
 * owner: "it should cover each line"). Each line takes its own direction from its first letter: an Arabic line's
 * full stop or comma at its end (on the left), in an English page too, and an English line's "?" at its end in an
 * Arabic one. The edges are measured in the letters' own size, so they keep their look at every text size.
 */
@Composable
fun SubtitleText(text: String, s: com.cinematv.app.data.repo.AppSettings, modifier: Modifier = Modifier, scale: Float = 1f) {
    val font = s.subFont
    val size = (24f * s.subtitleScale * scale * SubtitleChoices.sizeFactor(font)).sp
    val em = with(LocalDensity.current) { size.toPx() }
    val edge = s.subEdge
    val box = s.subBgOpacity
    val shadow = when (edge) {
        // (over a background the shadow needn't spread)
        "soft" -> Shadow(Color.Black, Offset(0f, em * 0.04f), em * (if (box < 0.3f) 0.2f else 0.04f))
        "sharp" -> Shadow(Color.Black.copy(alpha = 0.9f), Offset(em * 0.05f, em * 0.05f), 0f)
        else -> null
    }
    val outlined = edge == "outline" || edge == "outline_shadow"
    val layout = remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        text,
        color = subtitleColour(s.subColor),
        fontSize = size,
        lineHeight = size * SubtitleChoices.lineSpacing(s.subFont, text, s.subLineSpacing),
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
        onTextLayout = { layout.value = it },
        style = TextStyle(fontFamily = SubtitleChoices.fontFamily(s.subFont), textDirection = TextDirection.Content, shadow = shadow),
        modifier = modifier
            .padding(horizontal = (14 * scale).dp, vertical = (6 * scale).dp)
            .drawBehind {
                val l = layout.value ?: return@drawBehind
                if (box > 0f) {
                    // each line's box: as wide as the line, as tall as its letters reach (its own script's), with a
                    // little room round them; lines close together read as one block, their boxes meeting halfway;
                    // set far apart (a large Line spacing), each keeps its own box
                    val padX = em * 0.3f
                    val padY = em * 0.12f
                    val all = l.layoutInput.text.text
                    val boxes = ArrayList<FloatArray>()
                    for (i in 0 until l.lineCount) {
                        val left = minOf(l.getLineLeft(i), l.getLineRight(i))
                        val right = maxOf(l.getLineLeft(i), l.getLineRight(i))
                        if (right - left < 1f) continue
                        val r = SubtitleChoices.reach(font, all.substring(l.getLineStart(i), l.getLineEnd(i)))
                        val base = l.getLineBaseline(i)
                        boxes += floatArrayOf(left - padX, base - r.top * em - padY, right + padX, base + r.bottom * em + padY)
                    }
                    for (k in 0 until boxes.size - 1) {
                        val a = boxes[k]
                        val b = boxes[k + 1]
                        if (b[1] - a[3] < em * 0.35f) {
                            val mid = (a[3] + b[1]) / 2f
                            a[3] = mid + 0.5f
                            b[1] = mid - 0.5f
                        }
                    }
                    // one shape for them all, so where two meet the colour is even (no seam)
                    val corner = androidx.compose.ui.geometry.CornerRadius(em * 0.1f)
                    val shape = androidx.compose.ui.graphics.Path()
                    boxes.forEach { shape.addRoundRect(androidx.compose.ui.geometry.RoundRect(it[0], it[1], it[2], it[3], corner)) }
                    drawPath(shape, Color.Black.copy(alpha = box))
                }
                if (outlined) drawText(
                    l, color = Color.Black,
                    shadow = if (edge == "outline_shadow") Shadow(Color.Black.copy(alpha = 0.85f), Offset(em * 0.055f, em * 0.055f), em * 0.015f) else null,
                    drawStyle = androidx.compose.ui.graphics.drawscope.Stroke(width = em * 0.11f, join = androidx.compose.ui.graphics.StrokeJoin.Round),
                )
            },
    )
}
