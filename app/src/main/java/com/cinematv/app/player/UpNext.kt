package com.cinematv.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cinematv.app.ui.components.EpisodeTile
import com.cinematv.app.ui.components.panelEdge
import com.cinematv.app.ui.components.FallbackImage
import com.cinematv.app.ui.components.TvButton
import com.cinematv.app.ui.t
import com.cinematv.app.ui.theme.C
import com.cinematv.app.ui.theme.Ui

/**
 * Up next, at the end of an episode: the next one's picture (its still, else its number on a tile), its number and name,
 * and the button that plays it. While it will start by itself, the button's line fills as the time to it runs out
 * ([counting]: how far, 0..1; null when it won't start by itself), and the card keeps one width as the seconds go down.
 */
@Composable
internal fun UpNextCard(
    episode: String, name: String?, picture: String?, number: Int, button: String, counting: Float?,
    focus: FocusRequester, onPlay: () -> Unit,
    /** The button's widest text while it counts down (its first): the card keeps one width all the way down. */
    buttonWidest: String? = null,
) {
    Row(
        Modifier.background(Ui.PanelBg, Ui.ShapeL).panelEdge(Ui.ShapeL).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Box(Modifier.width(200.dp).aspectRatio(16f / 9f).clip(Ui.ShapeS).background(C.Surface)) {
            if (picture != null) FallbackImage(listOf(picture), null, Modifier.fillMaxSize()) { EpisodeTile(number, big = true) }
            else EpisodeTile(number, big = true)
        }
        Column(Modifier.widthIn(max = 280.dp).padding(end = 4.dp)) {
            Text(t("Up next"), style = MaterialTheme.typography.labelMedium)
            Text(episode, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!name.isNullOrBlank()) Text(
                com.cinematv.app.ui.Labels.own(name), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(12.dp))
            TvButton(button, Icons.Default.SkipNext, Modifier.focusRequester(focus), primary = true, progress = counting, widest = buttonWidest, onClick = onPlay)
        }
    }
}
