@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.cinematv.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.SpaceBar
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cinematv.app.ui.t
import com.cinematv.app.ui.theme.C
import com.cinematv.app.ui.theme.Ui

// English: 8 columns, a–z plus a few symbols used in titles.
private val EN_KEYS = listOf("abcdefgh", "ijklmnop", "qrstuvwx", "yz-'&:.!").map { row -> row.map { it.toString() } }
// Arabic: the same 8 columns as English, read right to left: the 28 letters in alphabetical order,
// then ء ة ى أ. (إ ؤ ئ aren't needed: search treats them as ا و ي.)
private val AR_KEYS = listOf(
    listOf("ا", "ب", "ت", "ث", "ج", "ح", "خ", "د"),
    listOf("ذ", "ر", "ز", "س", "ش", "ص", "ض", "ط"),
    listOf("ظ", "ع", "غ", "ف", "ق", "ك", "ل", "م"),
    listOf("ن", "ه", "و", "ي", "ء", "ة", "ى", "أ"),
)
private val DIGITS = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")
private const val COLS = 8

/**
 * Small on-screen keyboard for the remote: plain letters on a dark panel, a white pill on the
 * highlighted key. "ع / EN" switches Arabic / English, ⌨ opens the TV's own keyboard (voice typing),
 * holding OK on ⌫ clears everything.
 *
 * Letter and digit rows wrap around both ways (◀ on the first key → the last one, ▶ on the last →
 * the first). The bottom row and the suggestions lead on to the results: ▶ (◀ in Arabic) from the
 * bottom row goes straight to the All / Movies / Series tabs.
 */
@Composable
fun SearchKeyboard(
    arabic: Boolean,
    onType: (String) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    onToggleLanguage: () -> Unit,
    onSystemKeyboard: () -> Unit,
    firstKey: FocusRequester,
    systemKey: FocusRequester,
    resultsOnLeft: Boolean,
    tabs: SafeRequester? = null,
    memory: FocusMemory? = null,          // remembers the last key used (the results go back to it)
    key: Dp = 34.dp,
) {
    @Composable
    fun Modifier.kb(id: String): Modifier = if (memory != null) this.memorized(memory, id) else this
    val gap = 4.dp
    val total = key * COLS + gap * (COLS - 1)
    // The grid itself never flips with the app's language: Arabic rows run right to left inside it.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(
            Modifier.width(total + 20.dp).background(C.Surface.copy(alpha = 0.55f), Ui.ShapeL).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            val rows = if (arabic) AR_KEYS else EN_KEYS
            val letter = (total - gap * (COLS - 1)) / COLS
            rows.forEachIndexed { r, row ->
                KeyRow(row.size, wrap = true, rtl = arabic, top = r == 0) { c, m ->
                    KeyCap(
                        row[c], Modifier.width(letter).height(key).then(m).then(if (r == 0 && c == 0) Modifier.focusRequester(firstKey) else Modifier).kb("L$r:$c"),
                        big = arabic,
                    ) { onType(row[c]) }
                }
            }
            val w = (total - gap * (DIGITS.size - 1)) / DIGITS.size
            KeyRow(DIGITS.size, wrap = true) { c, m ->
                KeyCap(DIGITS[c], Modifier.width(w).height(key).then(m).kb("D$c")) { onType(DIGITS[c]) }
            }
            KeyRow(5, wrap = false, exitToResults = tabs, resultsOnLeft = resultsOnLeft) { c, m ->
                when (c) {
                    0 -> KeyCap(if (arabic) "EN" else "ع", Modifier.size(key).then(m).kb("B0"), accent = true) { onToggleLanguage() }
                    1 -> KeyCap(null, Modifier.size(key).then(m).focusRequester(systemKey).kb("B1"), icon = Icons.Default.Keyboard, description = t("System keyboard")) { onSystemKeyboard() }
                    2 -> KeyCap(null, Modifier.width(key * 2 + gap).height(key).then(m).kb("B2"), icon = Icons.Default.SpaceBar, description = t("Space")) { onType(" ") }
                    3 -> KeyCap(
                        null, Modifier.width(key * 2 + gap).height(key).then(m).kb("B3")
                            // holding OK on delete clears the whole search
                            .onPreviewKeyEvent { e ->
                                if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 4 &&
                                    e.nativeKeyEvent.keyCode in listOf(android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER)
                                ) onClear()
                                false
                            },
                        icon = Icons.AutoMirrored.Filled.Backspace, description = t("Delete"),
                    ) { onBackspace() }
                    else -> KeyCap(t("Clear"), Modifier.width(key * 2 + gap).height(key).then(m).kb("B4")) { onClear() }
                }
            }
        }
    }
}

/**
 * One keyboard row. [wrap]: the two end keys lead to each other. [rtl]: the keys run right to left
 * (Arabic letters). [exitToResults]: the end key on the results side goes straight there.
 */
@Composable
private fun KeyRow(
    count: Int,
    wrap: Boolean,
    rtl: Boolean = false,
    top: Boolean = false,
    exitToResults: SafeRequester? = null,
    resultsOnLeft: Boolean = false,
    content: @Composable (Int, Modifier) -> Unit,
) {
    val leftmost = remember { FocusRequester() }
    val rightmost = remember { FocusRequester() }
    // index of the key drawn at each end
    val leftIndex = if (rtl) count - 1 else 0
    val rightIndex = if (rtl) 0 else count - 1
    CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (c in 0 until count) {
                var m: Modifier = Modifier
                if (c == leftIndex) m = m.focusRequester(leftmost)
                if (c == rightIndex) m = m.focusRequester(rightmost)
                m = m.focusProperties {
                    if (top) up = FocusRequester.Cancel
                    if (wrap && c == leftIndex) left = rightmost
                    if (wrap && c == rightIndex) right = leftmost
                    // only when the tabs are on screen (a move to a missing item would close the app)
                    if (exitToResults != null && !resultsOnLeft && c == rightIndex) right = exitToResults.orDefault()
                    if (exitToResults != null && resultsOnLeft && c == leftIndex) left = exitToResults.orDefault()
                }
                content(c, m)
            }
        }
    }
}

@Composable
private fun KeyCap(
    text: String?,
    modifier: Modifier,
    big: Boolean = false,
    accent: Boolean = false,
    icon: ImageVector? = null,
    description: String? = null,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val bg by animateColorAsState(
        when { focused -> Color.White; accent -> C.Accent.copy(alpha = 0.8f); else -> Color.Transparent }, tween(90), label = "key",
    )
    val fg = if (focused) Color.Black else Color.White
    Box(
        modifier.clip(Ui.Pill).background(bg).pageSpot().clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) Icon(icon, description, tint = fg, modifier = Modifier.size(20.dp))
        else if (text != null) Text(
            text, color = fg, fontSize = if (big) 19.sp else if (text.length > 2) 13.sp else 17.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium, maxLines = 1,
        )
    }
}

/** Arabic-aware matching: أ/إ/آ = ا, ة = ه, ى = ي, ؤ = و, ئ = ي, no diacritics, ٠–٩ = 0–9. */
fun normalizeForSearch(s: String): String {
    val sb = StringBuilder(s.length)
    for (ch in s.lowercase()) {
        when (ch) {
            'أ', 'إ', 'آ', 'ٱ' -> sb.append('ا')
            'ة' -> sb.append('ه')
            'ى', 'ئ' -> sb.append('ي')
            'ؤ' -> sb.append('و')
            'ـ' -> Unit
            in 'ً'..'ْ' -> Unit
            in '٠'..'٩' -> sb.append('0' + (ch - '٠'))
            else -> sb.append(ch)
        }
    }
    return sb.toString().replace(Regex("\\s+"), " ").trim()
}
