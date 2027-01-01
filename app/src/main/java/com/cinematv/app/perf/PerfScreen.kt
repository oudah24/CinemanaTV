package com.cinematv.app.perf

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
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cinematv.app.ui.components.Chip
import com.cinematv.app.ui.components.tryFocus
import com.cinematv.app.ui.t
import com.cinematv.app.ui.theme.C
import com.cinematv.app.ui.theme.Txt
import com.cinematv.app.ui.theme.Ui
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Settings → About → Performance (development builds): what [Perf] has counted, renewed every two seconds; Reset starts it over. */
@Composable
fun PerfScreen() {
    var now by remember { mutableStateOf<PerfNow?>(null) }
    var round by remember { mutableIntStateOf(0) }
    LaunchedEffect(round) {
        while (true) {
            Perf.lookSoon()
            delay(if (now == null) 150 else 0)
            now = withContext(Dispatchers.IO) { Perf.now() }
            delay(2_000)
        }
    }
    now?.let { n -> PerfPage(n, onReset = { Perf.reset(); round++ }) }
}

@Composable
internal fun PerfPage(n: PerfNow, open: Int = 0, onReset: () -> Unit) {
    val tabs = remember(n) { report(n) }
    var tab by remember { mutableIntStateOf(open) }
    var sure by remember { mutableStateOf(false) }           // Reset pressed once: once more does it
    LaunchedEffect(sure) { if (sure) { delay(4_000); sure = false } }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(50); first.tryFocus() }
    Column(Modifier.fillMaxSize().background(C.Bg).padding(horizontal = Ui.Edge, vertical = 22.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            tabs.forEachIndexed { i, one ->
                // (moving onto a tab shows it)
                Chip(one.name, selected = i == tab, modifier = (if (i == open) Modifier.focusRequester(first) else Modifier).onFocusChanged { if (it.isFocused) { tab = i; sure = false } }) { tab = i }
            }
            Chip(if (sure) t("Press OK again to reset") else t("Reset"), selected = false) { if (sure) { sure = false; onReset() } else sure = true }
        }
        // what a photo needs to be read later: the build, the TV, how long it was in use, when
        val when_ = remember(n) { SimpleDateFormat("d MMM yyyy, HH:mm", Locale.US).format(Date(n.at)) }
        Text(
            listOf(n.version, "Android ${n.android}", n.tv, when_).joinToString("  ·  ") { shown(it) } +
                "  ·  " + t("in use for") + " " + shown(lasted(n.usedMs)) + "  ·  ${tab + 1} / ${tabs.size}",
            style = Txt.listNote, maxLines = 1, modifier = Modifier.padding(top = 10.dp, bottom = 12.dp),
        )
        val one = tabs[tab]
        if (one.left.isNotEmpty()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(36.dp)) {
            val gap = if (one.small) 8.dp else 14.dp
            Column(Modifier.weight(if (tab == 1) 0.85f else 1f), verticalArrangement = Arrangement.spacedBy(gap)) { one.left.forEach { PartView(it, one.small) } }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(gap)) { one.right.forEach { PartView(it, one.small) } }
        }
        one.under.forEach { Spacer(Modifier.height(10.dp)); PartView(it, one.small) }
    }
}

@Composable
private fun PartView(p: Part, small: Boolean) {
    val line = if (small) SMALL else LINE
    val pad = if (small) 0.dp else 1.dp
    Column(Modifier.fillMaxWidth()) {
        if (p.title.isNotEmpty()) Text(p.title, style = Txt.listNote.copy(color = C.Text, fontWeight = FontWeight.Bold), maxLines = 1, modifier = Modifier.padding(bottom = if (small) 1.dp else 4.dp))
        when (p) {
            is Part.Lines -> p.lines.forEach { (what, value) ->
                Row(Modifier.fillMaxWidth().padding(vertical = pad)) {
                    Text(what, style = line.copy(color = C.TextDim), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(10.dp))
                    Text(shown(value), style = line, maxLines = 1)
                }
            }
            is Part.Table -> {
                // (each column as wide as its longest words, so none is cut or runs into the next)
                val wide = p.head.indices.map { i -> maxOf(p.head[i].length * 0.85f, p.rows.maxOfOrNull { it.getOrElse(i) { "" }.length } ?.toFloat() ?: 0f) + 2f }
                TableRow(p.head, wide, line, pad, head = true)
                if (p.rows.isEmpty()) Text("—", style = line)
                p.rows.forEach { TableRow(it, wide, line, pad, head = false) }
            }
        }
    }
}

/** A table's line: the room shared by [wide], the numbers at their column's end. */
@Composable
private fun TableRow(cells: List<String>, wide: List<Float>, line: androidx.compose.ui.text.TextStyle, pad: androidx.compose.ui.unit.Dp, head: Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical = pad)) {
        cells.forEachIndexed { i, c ->
            Text(
                if (i == 0) c else shown(c), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                style = if (head) line.copy(color = C.TextDim, fontSize = 13.sp) else line.copy(color = if (i == 0) C.TextDim else Color.White),
                textAlign = if (i == 0) TextAlign.Start else TextAlign.End,
                modifier = Modifier.weight(wide[i]),
            )
        }
    }
}

private val SMALL = Txt.cardMeta.copy(fontSize = 14.sp, lineHeight = 17.sp, color = Color.White)
private val LINE = Txt.cardMeta.copy(fontSize = 16.sp, lineHeight = 20.sp, color = Color.White)
