@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.cinematv.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cinematv.app.ui.t
import com.cinematv.app.ui.theme.Motion
import com.cinematv.app.ui.theme.Ui



private const val COLS = 6
// English: a–z, then 1–0, six to a row (as on Prime Video).
internal val EN_KEYS = ("abcdefghijklmnopqrstuvwxyz" + "1234567890").map { it.toString() }.chunked(COLS)
// Arabic: the 28 letters in alphabetical order, then ء ة ى أ, six to a row, read right to left; then the digits,
// left to right as on Arabic phone keyboards (1 2 3 4 beside ى أ, then 5–0 under them). The rows are laid out right
// to left, so the digits are listed backwards. (إ ؤ ئ aren't needed: search treats them as ا و ي.)
internal val AR_KEYS = (
    listOf(
        "ا", "ب", "ت", "ث", "ج", "ح", "خ", "د", "ذ", "ر", "ز", "س", "ش", "ص", "ض", "ط",
        "ظ", "ع", "غ", "ف", "ق", "ك", "ل", "م", "ن", "ه", "و", "ي", "ء", "ة", "ى", "أ",
    ) + "4321098765".map { it.toString() }
).chunked(COLS)
private val KEY_W = 44.dp
private val KEY_H = 40.dp
private val KEY_GAP = 2.dp
private val KEY_CORNER = Ui.RadiusM    // the same corners as every other highlight

/** How wide the search keyboard is (the typed line above it is as wide). */
val KEYBOARD_WIDTH = KEY_W * COLS + KEY_GAP * (COLS - 1)

/**
 * The search page's keyboard for the remote, simple like Prime Video's: the letters and digits as
 * plain characters, six to a row (only the highlighted key gets a shape), and one row below with
 * space, delete and Clear. Holding OK on delete clears everything too. Arabic has its own letters,
 * read right to left.
 *
 * ◀ from the first column opens the side menu and ▶ from the last goes on to the suggestions and
 * results (mirrored in Arabic). Every key is kept in [memory] (coming back from the results lands on
 * the key used last).
 */
@Composable
fun SearchKeyboard(
    arabic: Boolean,
    onType: (String) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    firstKey: FocusRequester,
    memory: FocusMemory,
    modifier: Modifier = Modifier,
) {
    val rows = if (arabic) AR_KEYS else EN_KEYS
    // the keys run in their letters' own direction (Arabic right to left), whatever the app's language
    CompositionLocalProvider(LocalLayoutDirection provides if (arabic) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        // one white square slides from key to key (Netflix: GlideHighlight)
        val glide = rememberGlideHighlight(KEY_CORNER, Motion.KeySlide)
        Column(modifier.width(KEYBOARD_WIDTH).glideGroup(glide), verticalArrangement = Arrangement.spacedBy(KEY_GAP)) {
            rows.forEachIndexed { r, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(KEY_GAP)) {
                    row.forEachIndexed { c, ch ->
                        KeyCap(
                            ch,
                            Modifier.size(KEY_W, KEY_H)
                                .then(if (r == 0 && c == 0) Modifier.focusRequester(firstKey) else Modifier)
                                .memorized(memory, "K$r:$c"),
                            glide, "K$r:$c",
                            big = arabic && ch[0].isLetter(),
                        ) { onType(ch) }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            val wide = KEY_W * 2 + KEY_GAP
            // ▼ from this last row stays here (it never jumps across to the results)
            Row(horizontalArrangement = Arrangement.spacedBy(KEY_GAP), modifier = Modifier.focusProperties { down = FocusRequester.Cancel }) {
                KeyCap(null, Modifier.size(wide, KEY_H).memorized(memory, "B0"), glide, "B0", icon = Icons.Default.SpaceBar, description = t("Space")) { onType(" ") }
                KeyCap(
                    null,
                    Modifier.size(wide, KEY_H).memorized(memory, "B1")
                        // holding OK on delete clears the whole search
                        .onPreviewKeyEvent { e ->
                            if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 4 &&
                                e.nativeKeyEvent.keyCode in listOf(android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER)
                            ) onClear()
                            false
                        },
                    glide, "B1",
                    icon = Icons.AutoMirrored.Filled.Backspace, description = t("Delete"),
                ) { onBackspace() }
                KeyCap(t("Clear"), Modifier.size(wide, KEY_H).memorized(memory, "B2"), glide, "B2") { onClear() }
            }
        }
    }
}

/**
 * The two keys at the end of the typed line: the keyboard's letters (ع / EN) and the TV's own
 * keyboard (voice typing). ▲ from them stays.
 */
@Composable
fun SearchLineKeys(
    arabic: Boolean,
    onToggleLanguage: () -> Unit,
    onSystemKeyboard: () -> Unit,
    systemKey: FocusRequester,
    memory: FocusMemory,
) {
    val glide = rememberGlideHighlight(KEY_CORNER, Motion.KeySlide)
    Row(horizontalArrangement = Arrangement.spacedBy(KEY_GAP), modifier = Modifier.focusProperties { up = FocusRequester.Cancel }.glideGroup(glide)) {
        KeyCap(if (arabic) "EN" else "ع", Modifier.size(KEY_W, KEY_H).memorized(memory, "T0"), glide, "T0", big = !arabic) { onToggleLanguage() }
        KeyCap(
            null, Modifier.size(KEY_W, KEY_H).focusRequester(systemKey).memorized(memory, "T1"), glide, "T1",
            icon = Icons.Default.Keyboard, description = t("System keyboard"),
        ) { onSystemKeyboard() }
    }
}

/**
 * A key: its character or icon on nothing at all; the keyboard's one white square ([glide]) slides onto the
 * highlighted key, its character dark on it.
 */
@Composable
private fun KeyCap(
    text: String?,
    modifier: Modifier,
    glide: GlideHighlight,
    key: String,
    big: Boolean = false,
    icon: ImageVector? = null,
    description: String? = null,
    onClick: () -> Unit,
) {
    Box(
        modifier.glideItem(glide, key).pageSpot()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) Icon(icon, description, tint = Color.White, modifier = Modifier.size(22.dp))
        else if (text != null) Text(
            text, color = Color.White, fontSize = if (big) 21.sp else if (text.length > 2) 14.sp else 19.sp,
            fontWeight = FontWeight.Medium, maxLines = 1,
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
            // as typed on a Kurdish or Persian keyboard (common in Iraq): the Arabic letters titles are written with
            'ی', 'ێ' -> sb.append('ي')
            'ک' -> sb.append('ك')
            'ە', 'ھ' -> sb.append('ه')
            in '۰'..'۹' -> sb.append('0' + (ch - '۰'))
            'ـ' -> Unit
            in 'ً'..'ْ' -> Unit
            in '٠'..'٩' -> sb.append('0' + (ch - '٠'))
            else -> sb.append(ch)
        }
    }
    return sb.toString().replace(SPACES, " ").trim()
}

private val APOSTROPHES = Regex("['’`]")
private val PUNCTUATION = Regex("[\\p{P}\\p{S}]+")
private val SPACES = Regex("\\s+")

/**
 * [normalizeForSearch] without punctuation, for matching what was typed on the keyboard (which has
 * no symbols) against titles: "Spider-Man: Homecoming" → "spider man homecoming", "Grey's" → "greys".
 */
fun plainForSearch(s: String): String =
    normalizeForSearch(s).replace(APOSTROPHES, "").replace(PUNCTUATION, " ").replace(SPACES, " ").trim()
