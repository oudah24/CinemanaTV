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

// Compact 8-column grids. Digits sit in their own row that is always visible (no page switching).
private val EN_KEYS = listOf("abcdefgh", "ijklmnop", "qrstuvwx", "yz-'&:.!").map { row -> row.map { it.toString() } }
private val AR_KEYS = listOf(
    listOf("ا", "ب", "ت", "ث", "ج", "ح", "خ", "د"),
    listOf("ذ", "ر", "ز", "س", "ش", "ص", "ض", "ط"),
    listOf("ظ", "ع", "غ", "ف", "ق", "ك", "ل", "م"),
    listOf("ن", "ه", "و", "ي", "ة", "ى", "أ", "إ"),
    listOf("آ", "ء", "ؤ", "ئ", "-", ":", "'", "&"),
)
private val DIGITS = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")
private const val COLS = 8

/**
 * Small on-screen keyboard for the remote: plain letters on a dark panel, a white pill on the
 * highlighted key. "ع / EN" switches Arabic / English, ⌨ opens the TV's own keyboard (voice typing),
 * holding OK on ⌫ clears everything.
 *
 * Each row wraps around on the side away from the results: in English, Left on the first key jumps
 * to the last one (Right on the last key moves on to the results); in Arabic the other way round.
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
    key: Dp = 34.dp,
) {
    val gap = 4.dp
    val total = key * COLS + gap * (COLS - 1)
    // Letters are laid out left→right in both languages, so the grid never flips under you.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(
            Modifier.background(C.Surface.copy(alpha = 0.55f), Ui.ShapeL).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            val rows = if (arabic) AR_KEYS else EN_KEYS
            rows.forEachIndexed { r, row ->
                WrapRow(row.size, resultsOnLeft, top = r == 0) { c, wrap ->
                    KeyCap(
                        row[c], Modifier.size(key).then(wrap).then(if (r == 0 && c == 0) Modifier.focusRequester(firstKey) else Modifier),
                        big = arabic,
                    ) { onType(row[c]) }
                }
            }
            val w = (total - gap * (DIGITS.size - 1)) / DIGITS.size
            WrapRow(DIGITS.size, resultsOnLeft) { c, wrap ->
                KeyCap(DIGITS[c], Modifier.width(w).height(key).then(wrap)) { onType(DIGITS[c]) }
            }
            WrapRow(5, resultsOnLeft) { c, wrap ->
                when (c) {
                    0 -> KeyCap(if (arabic) "EN" else "ع", Modifier.size(key).then(wrap), accent = true) { onToggleLanguage() }
                    1 -> KeyCap(null, Modifier.size(key).then(wrap).focusRequester(systemKey), icon = Icons.Default.Keyboard, description = t("System keyboard")) { onSystemKeyboard() }
                    2 -> KeyCap(null, Modifier.width(key * 2 + gap).height(key).then(wrap), icon = Icons.Default.SpaceBar, description = t("Space")) { onType(" ") }
                    3 -> KeyCap(
                        null, Modifier.width(key * 2 + gap).height(key).then(wrap)
                            // holding OK on delete clears the whole search
                            .onPreviewKeyEvent { e ->
                                if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 4 &&
                                    e.nativeKeyEvent.keyCode in listOf(android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER)
                                ) onClear()
                                false
                            },
                        icon = Icons.AutoMirrored.Filled.Backspace, description = t("Delete"),
                    ) { onBackspace() }
                    else -> KeyCap(t("Clear"), Modifier.width(key * 2 + gap).height(key).then(wrap)) { onClear() }
                }
            }
        }
    }
}

/** One keyboard row whose end keys wrap around (see [SearchKeyboard]). Nothing above the top row. */
@Composable
private fun WrapRow(count: Int, resultsOnLeft: Boolean, top: Boolean = false, content: @Composable (Int, Modifier) -> Unit) {
    val first = remember { FocusRequester() }
    val last = remember { FocusRequester() }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (c in 0 until count) {
            var m: Modifier = Modifier
            if (c == 0) m = m.focusRequester(first)
            if (c == count - 1) m = m.focusRequester(last)
            m = m.focusProperties {
                if (top) up = FocusRequester.Cancel
                if (c == 0 && !resultsOnLeft) left = last
                if (c == count - 1 && resultsOnLeft) right = first
            }
            content(c, m)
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
        modifier.clip(Ui.Pill).background(bg).clickable(interactionSource = source, indication = null, onClick = onClick),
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
