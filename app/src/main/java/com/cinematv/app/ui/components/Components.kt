@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.cinematv.app.ui.components

import androidx.compose.animation.core.animateDpAsState
import com.cinematv.app.ui.t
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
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
    val scale by animateFloatAsState(
        if (focused) focusedScale else 1f,
        androidx.compose.animation.core.spring(dampingRatio = 0.75f, stiffness = 380f),
        label = "scale",
    )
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
    showEpisode: Boolean = false,
    episodePrefix: String = "",
    focusKey: String? = null,
    onFocus: () -> Unit = {},
    onClick: () -> Unit,
) {
    Column(modifier.width(width)) {
        Box(
            Modifier
                .width(width)
                .aspectRatio(2f / 3f)
                .restoreFocus(focusKey)
                .tvFocusable(onFocus = { Prefetch.onFocus(video); onFocus() }, onClick = { focusKey?.let { FocusRestore.save(it) }; onClick() })
                .background(C.Surface)
        ) {
            var failed by remember(video.thumb) { mutableStateOf(false) }
            if (video.thumb == null || failed) TitleArt(video.title(preferArabic))
            if (video.thumb != null) AsyncImage(
                model = video.thumb,
                contentDescription = video.title(preferArabic),
                contentScale = ContentScale.Crop,
                onError = { failed = true },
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
            video.title(preferArabic).ifBlank { " " },
            style = MaterialTheme.typography.labelMedium.copy(color = C.TextDim),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (showEpisode) {
            // always reserve the line so every card in the row has the same height
            Text(
                if (video.episodeNo > 0) "$episodePrefix" + "S${video.seasonNo} · E${video.episodeNo}" else " ",
                color = C.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1,
            )
        }
    }
}

/** Landscape card used by t("Continue watching"). */
@Composable
fun WideCard(
    title: String,
    subtitle: String?,
    image: String?,
    progress: Float,
    modifier: Modifier = Modifier,
    badge: String? = null,
    focusKey: String? = null,
    onFocus: () -> Unit = {},
    onClick: () -> Unit,
) {
    Column(modifier.width(260.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .restoreFocus(focusKey)
                .tvFocusable(onFocus = onFocus, onClick = { focusKey?.let { FocusRestore.save(it) }; onClick() })
                .background(C.Surface)
        ) {
            var failed by remember(image) { mutableStateOf(false) }
            if (image.isNullOrBlank() || failed) TitleArt(title)
            if (!image.isNullOrBlank()) AsyncImage(
                model = image, contentDescription = title, contentScale = ContentScale.Crop,
                onError = { failed = true }, modifier = Modifier.fillMaxSize(),
            )
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f)))))
            if (badge != null) {
                Text(
                    badge, color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                        .background(Color.White.copy(alpha = 0.92f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                )
            }
            if (progress > 0f && progress < 0.999f) {
                Icon(
                    Icons.Default.PlayArrow, null, tint = Color.White,
                    modifier = Modifier.align(Alignment.Center).size(44.dp)
                        .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(50)).padding(8.dp)
                )
                ProgressStrip(progress, Modifier.align(Alignment.BottomStart))
            }
            if (progress >= 0.999f) ProgressStrip(1f, Modifier.align(Alignment.BottomStart))
        }
        Spacer(Modifier.height(8.dp))
        Text(title.ifBlank { " " }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        // always reserve the subtitle line (fixed card height → rows never change height while scrolling)
        Text(subtitle?.takeIf { it.isNotBlank() } ?: " ", style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

/** Stand-in for a missing poster: the title on a styled background. */
@Composable
fun TitleArt(title: String) {
    Box(
        Modifier.fillMaxSize().background(
            Brush.linearGradient(listOf(C.SurfaceHi, C.Surface, C.Accent.copy(alpha = 0.35f)))
        ).padding(12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            title.ifBlank { "CINEMANA" }, color = C.Text, fontWeight = FontWeight.Bold, fontSize = 17.sp,
            maxLines = 4, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            lineHeight = 21.sp,
        )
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
        Text(text, color = fg, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
    }
}

@Composable
fun Chip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val bg = when { focused -> Color.White; selected -> C.Accent; else -> C.SurfaceHi }
    val fg = if (focused) Color.Black else Color.White
    Text(
        text, color = fg, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false,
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
    showEpisode: Boolean = false,
    focusKeyPrefix: String? = null,
) {
    Column(Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 48.dp, bottom = 10.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            items(items.distinctBy { it.id }, key = { it.id }) { v ->
                val key = focusKeyPrefix?.let { "$it/${v.id}" }
                if (wide) WideCard(
                    v.title(preferArabic), v.year, v.poster, progressOf(v.id) ?: 0f, focusKey = key,
                    onFocus = { Prefetch.onFocus(v); onFocus(v) }, onClick = { onClick(v) },
                )
                else PosterCard(v, preferArabic, progress = progressOf(v.id), showEpisode = showEpisode, focusKey = key, onFocus = { onFocus(v) }, onClick = { onClick(v) })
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
        TvButton(t("Try again"), onClick = onRetry)
    }
}

/** Collapsible side navigation rail. It overlays the content (nothing behind it moves). */
data class RailItem(val key: String, val label: String, val icon: ImageVector)

val RAIL_COLLAPSED = 84.dp

@Composable
fun SideRail(items: List<RailItem>, selected: String, onSelect: (String) -> Unit, header: @Composable (Boolean) -> Unit) {
    var railFocus by remember { mutableStateOf(false) }
    // While Back is putting the highlight back on a card, the menu doesn't open (no flash).
    val hasFocus = railFocus && !FocusRestore.restoring
    val ease = androidx.compose.animation.core.FastOutSlowInEasing
    val width by animateDpAsState(if (hasFocus) 236.dp else RAIL_COLLAPSED, androidx.compose.animation.core.tween(260, easing = ease), label = "rail")
    val open by animateFloatAsState(if (hasFocus) 1f else 0f, androidx.compose.animation.core.tween(260, easing = ease), label = "railOpen")
    val requesters = remember(items) { items.associate { it.key to FocusRequester() } }
    // Entering the menu always lands on the section you're in (plain focus request, no experimental APIs).
    val currentSelected by rememberUpdatedState(selected)
    LaunchedEffect(hasFocus) {
        if (hasFocus) runCatching { requesters[currentSelected]?.requestFocus() }
    }

    Box(Modifier.fillMaxHeight()) {
        // soft shadow that fades in over the content while the menu is open
        if (open > 0.01f) Box(
            Modifier.fillMaxHeight().width(width + 260.dp).background(
                Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.85f * open), Color.Black.copy(alpha = 0.45f * open), Color.Transparent))
            )
        )
        Column(
            Modifier
                .fillMaxHeight()
                .width(width)
                .background(androidx.compose.ui.graphics.lerp(C.Bg, Color(0xFF050507), open))
                .onFocusChanged { railFocus = it.hasFocus }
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
                val bg by androidx.compose.animation.animateColorAsState(if (focused) Color.White else Color.Transparent, label = "railBg")
                Row(
                    Modifier
                        .fillMaxWidth()
                        .focusRequester(requesters.getValue(item.key))
                        .clip(RoundedCornerShape(12.dp))
                        .background(bg)
                        .clickable(interactionSource = source, indication = null) { onSelect(item.key) }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(contentAlignment = Alignment.CenterStart) {
                        Icon(
                            item.icon, item.label,
                            tint = when { focused -> Color.Black; isSel -> Color.White; else -> C.TextDim },
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    androidx.compose.animation.AnimatedVisibility(
                        visible = hasFocus,
                        enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220, delayMillis = 60)),
                        exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(90)),
                    ) {
                        Text(
                            t(item.label), color = if (focused) Color.Black else if (isSel) Color.White else C.TextDim,
                            style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false,
                            modifier = Modifier.padding(start = 16.dp),
                        )
                    }
                }
            }
        }
    }
}

/** Small round icon button (carousel arrows etc.). */
@Composable
fun RoundIconButton(icon: ImageVector, description: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.12f else 1f, label = "rib")
    Box(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .size(40.dp)
            .clip(RoundedCornerShape(50))
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.12f))
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, tint = if (focused) Color.Black else Color.White, modifier = Modifier.size(24.dp))
    }
}

/** Round photo + name + role, used in t("Cast & crew"). */
@Composable
fun PersonCard(person: com.cinematv.app.data.model.Person, focusKey: String? = null, onClick: () -> Unit) {
    Column(Modifier.width(112.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(96.dp)
                .restoreFocus(focusKey)
                .tvFocusable(shape = RoundedCornerShape(50), focusedScale = 1.1f, onClick = { focusKey?.let { FocusRestore.save(it) }; onClick() })
                .background(C.SurfaceHi, RoundedCornerShape(50)),
            contentAlignment = Alignment.Center,
        ) {
            Text(person.name.take(1).uppercase(), color = C.TextDim, fontSize = 32.sp, fontWeight = FontWeight.Bold)
            var failed by remember(person.image) { mutableStateOf(false) }
            if (!person.image.isNullOrBlank() && !failed) AsyncImage(
                model = person.image, contentDescription = person.name, contentScale = ContentScale.Crop,
                onError = { failed = true },
                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(50)),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(person.name, style = MaterialTheme.typography.labelMedium.copy(color = C.Text), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(person.role.takeIf { it.isNotBlank() }?.let { com.cinematv.app.ui.t(it) } ?: " ", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
