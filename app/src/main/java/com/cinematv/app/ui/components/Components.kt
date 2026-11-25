package com.cinematv.app.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.cinematv.app.data.model.Video
import com.cinematv.app.ui.theme.C

/** Focus-aware clickable: scales up and draws a white outline when focused with the D-pad. */
@Composable
fun Modifier.tvFocusable(
    shape: RoundedCornerShape = RoundedCornerShape(10.dp),
    focusedScale: Float = 1.08f,
    onFocus: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) focusedScale else 1f, label = "scale")
    LaunchedEffect(focused) { if (focused) onFocus?.invoke() }
    return this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .border(if (focused) 3.dp else 0.dp, if (focused) C.Focus else Color.Transparent, shape)
        .clip(shape)
        .clickable(interactionSource = source, indication = null, onClick = onClick)
}

@Composable
fun PosterCard(
    video: Video,
    preferArabic: Boolean,
    modifier: Modifier = Modifier,
    width: Dp = 150.dp,
    progress: Float? = null,
    onFocus: () -> Unit = {},
    onClick: () -> Unit,
) {
    Column(modifier.width(width)) {
        Box(
            Modifier
                .width(width)
                .aspectRatio(2f / 3f)
                .tvFocusable(onFocus = onFocus, onClick = onClick)
                .background(C.Surface)
        ) {
            AsyncImage(
                model = video.thumb,
                contentDescription = video.title(preferArabic),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            video.stars?.toDoubleOrNull()?.takeIf { it > 0 }?.let { stars ->
                Text(
                    "★ ${"%.1f".format(stars)}",
                    color = C.Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
            if (progress != null && progress > 0f) ProgressStrip(progress, Modifier.align(Alignment.BottomStart))
        }
        Spacer(Modifier.height(8.dp))
        Text(
            video.title(preferArabic),
            style = MaterialTheme.typography.labelMedium.copy(color = C.TextDim),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Landscape card used by "Continue watching". */
@Composable
fun WideCard(
    title: String,
    subtitle: String?,
    image: String?,
    progress: Float,
    modifier: Modifier = Modifier,
    onFocus: () -> Unit = {},
    onClick: () -> Unit,
) {
    Column(modifier.width(260.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .tvFocusable(onFocus = onFocus, onClick = onClick)
                .background(C.Surface)
        ) {
            AsyncImage(model = image, contentDescription = title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f)))))
            if (progress > 0f) {
                Icon(
                    Icons.Default.PlayArrow, null, tint = Color.White,
                    modifier = Modifier.align(Alignment.Center).size(44.dp)
                        .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(50)).padding(8.dp)
                )
                ProgressStrip(progress, Modifier.align(Alignment.BottomStart))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        subtitle?.let { Text(it, style = MaterialTheme.typography.labelMedium, maxLines = 1) }
    }
}

@Composable
fun ProgressStrip(progress: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = 0.25f))) {
        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().background(C.Accent))
    }
}

/** Pill button – solid white when focused, like Netflix / Prime. */
@Composable
fun TvButton(
    text: String,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    onFocus: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    LaunchedEffect(focused) { if (focused) onFocus?.invoke() }
    val bg = when {
        focused -> Color.White
        primary -> Color.White.copy(alpha = 0.22f)
        else -> Color.White.copy(alpha = 0.12f)
    }
    val fg = if (focused) Color.Black else Color.White
    val scale by animateFloatAsState(if (focused) 1.05f else 1f, label = "btn")
    Row(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(50))
            .background(bg)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = fg, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = fg, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun Chip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val bg = when { focused -> Color.White; selected -> C.Accent; else -> C.SurfaceHi }
    val fg = if (focused) Color.Black else Color.White
    Text(
        text, color = fg, style = MaterialTheme.typography.labelLarge,
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp)
    )
}

@Composable
fun MediaRow(
    title: String,
    items: List<Video>,
    preferArabic: Boolean,
    progressOf: (String) -> Float? = { null },
    onFocus: (Video) -> Unit,
    onClick: (Video) -> Unit,
    trailing: (@Composable () -> Unit)? = null,
    wide: Boolean = false,
) {
    Column(Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 48.dp, bottom = 10.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            items(items.distinctBy { it.id }, key = { it.id }) { v ->
                if (wide) WideCard(v.title(preferArabic), v.year, v.poster, progressOf(v.id) ?: 0f, onFocus = { onFocus(v) }, onClick = { onClick(v) })
                else PosterCard(v, preferArabic, progress = progressOf(v.id), onFocus = { onFocus(v) }, onClick = { onClick(v) })
            }
            if (trailing != null) item { trailing() }
        }
    }
}

@Composable
fun Loading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = C.Accent)
    }
}

@Composable
fun ErrorState(message: String, onRetry: () -> Unit) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(message, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(24.dp))
        TvButton("Try again", onClick = onRetry)
    }
}

/** Collapsible side navigation rail (expands while it holds focus). */
data class RailItem(val key: String, val label: String, val icon: ImageVector)

@Composable
fun SideRail(items: List<RailItem>, selected: String, onSelect: (String) -> Unit, header: @Composable (Boolean) -> Unit) {
    var hasFocus by remember { mutableStateOf(false) }
    val width by animateDpAsState(if (hasFocus) 230.dp else 84.dp, label = "rail")
    Column(
        Modifier
            .fillMaxHeight()
            .width(width)
            .background(
                if (hasFocus) Brush.horizontalGradient(listOf(Color.Black, Color.Black.copy(alpha = 0.92f)))
                else Brush.horizontalGradient(listOf(C.Bg, C.Bg))
            )
            .onFocusChanged { hasFocus = it.hasFocus }
            .verticalScroll(rememberScrollState())   // short screens (phones) can still reach every item
            .padding(vertical = 20.dp, horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        header(hasFocus)
        Spacer(Modifier.height(14.dp))
        items.forEach { item ->
            val source = remember { MutableInteractionSource() }
            val focused by source.collectIsFocusedAsState()
            val isSel = item.key == selected
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (focused) Color.White else Color.Transparent)
                    .clickable(interactionSource = source, indication = null) { onSelect(item.key) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    item.icon, item.label,
                    tint = when { focused -> Color.Black; isSel -> C.Accent; else -> C.TextDim },
                    modifier = Modifier.size(26.dp)
                )
                if (hasFocus) {
                    Spacer(Modifier.width(16.dp))
                    Text(item.label, color = if (focused) Color.Black else C.Text, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                }
            }
        }
    }
}
