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
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.SpaceBar
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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

private val EN_KEYS = listOf(
    "abcdef", "ghijkl", "mnopqr", "stuvwx", "yz1234", "567890",
).map { row -> row.map { it.toString() } }

// 28 letters + the forms used in titles, then Arabic-Indic digits.
private val AR_KEYS = listOf(
    listOf("ا", "ب", "ت", "ث", "ج", "ح"),
    listOf("خ", "د", "ذ", "ر", "ز", "س"),
    listOf("ش", "ص", "ض", "ط", "ظ", "ع"),
    listOf("غ", "ف", "ق", "ك", "ل", "م"),
    listOf("ن", "ه", "و", "ي", "ة", "ى"),
    listOf("أ", "إ", "آ", "ء", "ؤ", "ئ"),
)
private val AR_DIGITS = listOf(
    listOf("١", "٢", "٣", "٤", "٥", "٦"),
    listOf("٧", "٨", "٩", "٠", "-", ":"),
    listOf("1", "2", "3", "4", "5", "6"),
    listOf("7", "8", "9", "0", "&", "'"),
)

/**
 * On-screen keyboard for the remote (Netflix style): a grid of letters on the left of Search.
 * "ع / EN" switches between the Arabic and English layouts. Holding OK on ⌫ clears everything.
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
    keySize: Dp = 44.dp,
) {
    var digits by remember(arabic) { mutableStateOf(false) }
    // Letters are laid out left→right in both languages, so the grid never flips under you.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val rows = if (arabic) (if (digits) AR_DIGITS else AR_KEYS) else EN_KEYS
            rows.forEachIndexed { r, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEachIndexed { c, key ->
                        KeyCap(
                            key, Modifier.size(keySize).then(if (r == 0 && c == 0) Modifier.focusRequester(firstKey) else Modifier),
                            big = arabic,
                        ) { onType(key) }
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            val wide = keySize * 2 + 6.dp
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                KeyCap(null, Modifier.width(wide).height(keySize), icon = Icons.Default.SpaceBar, description = t("Space")) { onType(" ") }
                KeyCap(
                    null, Modifier.width(wide).height(keySize)
                        // holding OK on delete clears the whole search
                        .onPreviewKeyEvent { e ->
                            if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 4 &&
                                e.nativeKeyEvent.keyCode in listOf(android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER)
                            ) onClear()
                            false
                        },
                    icon = Icons.AutoMirrored.Filled.Backspace, description = t("Delete"),
                ) { onBackspace() }
                KeyCap(if (arabic) "EN" else "ع", Modifier.size(keySize), accent = true) { onToggleLanguage() }
                if (arabic) KeyCap(if (digits) "أب" else "١٢", Modifier.size(keySize)) { digits = !digits }
                else KeyCap("-", Modifier.size(keySize)) { onType("-") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                KeyCap(t("Clear"), Modifier.width(wide).height(keySize)) { onClear() }
                KeyCap(null, Modifier.width(keySize * 4 + 18.dp).height(keySize), icon = Icons.Default.Keyboard, description = t("System keyboard"), label = t("System keyboard")) { onSystemKeyboard() }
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
    label: String? = null,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val bg by animateColorAsState(
        when { focused -> Color.White; accent -> C.Accent.copy(alpha = 0.85f); else -> C.Surface }, tween(110), label = "key",
    )
    val fg = if (focused) Color.Black else Color.White
    Box(
        modifier.clip(Ui.ShapeS).background(bg).clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, description, tint = fg, modifier = Modifier.size(24.dp))
            if (label != null) { Spacer(Modifier.width(8.dp)); Text(label, color = fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
        }
        else if (text != null) Text(
            if (text.length == 1 && text[0].isLetter() && !big) text.uppercase() else text,
            color = fg, fontSize = if (big) 22.sp else if (text.length > 2) 14.sp else 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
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
