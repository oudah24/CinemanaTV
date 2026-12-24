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
    fun spacings() = (90..200 step 5).map { spacing(it / 100f) }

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

    /**
     * How much further apart lines with Arabic are set than the Line spacing says, so that at its usual ×1.25 two
     * Arabic lines never touch: each typeface's Arabic reaches from the top of an alef to the bottom of a yeh about
     * (semi-bold, in its own size) Google Sans 1.57, Cascadia Code 1.36, Alyamama 1.28, Lateef 1.18 (measured with
     * HarfBuzz on real sentences), plus a tenth of the size between them. The TV's own is drawn for it already.
     */
    fun arabicSpacing(key: String) = when (key) {
        "tv" -> 1f
        "lateef" -> 1.04f
        "alyamama" -> 1.11f
        "cascadia" -> 1.17f
        else -> 1.34f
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
    val size = (24f * s.subtitleScale * scale * SubtitleChoices.sizeFactor(s.subFont)).sp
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
        lineHeight = size * s.subLineSpacing * (if (com.cinematv.app.ui.theme.hasArabic(text)) SubtitleChoices.arabicSpacing(s.subFont) else 1f),
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
        onTextLayout = { layout.value = it },
        style = TextStyle(fontFamily = SubtitleChoices.fontFamily(s.subFont), textDirection = TextDirection.Content, shadow = shadow),
        modifier = modifier
            .padding(horizontal = (14 * scale).dp, vertical = (6 * scale).dp)
            .drawBehind {
                val l = layout.value ?: return@drawBehind
                if (box > 0f) {
                    // one shape for all the lines' boxes, so where two meet the colour is even (no seam)
                    val pad = em * 0.3f
                    val corner = androidx.compose.ui.geometry.CornerRadius(em * 0.1f)
                    val shape = androidx.compose.ui.graphics.Path()
                    for (i in 0 until l.lineCount) {
                        val left = l.getLineLeft(i).coerceAtMost(l.getLineRight(i))
                        val right = l.getLineRight(i).coerceAtLeast(l.getLineLeft(i))
                        if (right - left < 1f) continue
                        shape.addRoundRect(
                            androidx.compose.ui.geometry.RoundRect(
                                left - pad, l.getLineTop(i) - 0.5f, right + pad, l.getLineBottom(i) + 0.5f, corner,
                            ),
                        )
                    }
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
