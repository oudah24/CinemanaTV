@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.cinematv.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.cinematv.app.BuildConfig
import com.cinematv.app.ui.components.TvButton
import com.cinematv.app.ui.t
import com.cinematv.app.ui.theme.C
import com.cinematv.app.update.UpdateInfo
import com.cinematv.app.update.Updater
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Shared by the launch check and Settings → "Check for updates". */
object UpdateUi {
    var info by mutableStateOf<UpdateInfo?>(null)
    var showing by mutableStateOf(false)
    var checking by mutableStateOf(false)
    var lastResult by mutableStateOf<String?>(null)   // shown in Settings after a manual check
    private var checkedOnLaunch = false

    suspend fun check(manual: Boolean) {
        if (!manual && checkedOnLaunch) return
        checkedOnLaunch = true
        checking = true
        val found = Updater.check()
        checking = false
        info = found
        if (found != null) showing = true
        lastResult = if (found != null) null else t("You have the latest version")
    }
}

@Composable
fun UpdatePrompt() {
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { delay(4_000); UpdateUi.check(manual = false) }
    val info = UpdateUi.info
    if (!UpdateUi.showing || info == null) return

    val context = LocalContext.current
    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var needsPermission by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    LaunchedEffect(needsPermission, progress == null) { delay(80); runCatching { first.requestFocus() } }
    BackHandler { if (progress == null) UpdateUi.showing = false }

    fun start() {
        if (Updater.needsInstallPermission(context)) { needsPermission = true; return }
        needsPermission = false; error = null; progress = 0f
        scope.launch {
            runCatching { Updater.download(info) { progress = it } }
                .onSuccess { apk -> progress = null; UpdateUi.showing = false; Updater.install(context, apk) }
                .onFailure { progress = null; error = it.message ?: t("Download failed") }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.75f)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(480.dp).background(C.Surface, RoundedCornerShape(18.dp)).padding(30.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(t("Update available"), style = MaterialTheme.typography.headlineSmall)
            Text(
                t("A new version of Cinemana TV is ready") + " (${BuildConfig.VERSION_NAME} → 1.2.${info.build}).",
                style = MaterialTheme.typography.bodyLarge,
            )
            when {
                progress != null -> {
                    Text(t("Downloading…") + " ${((progress ?: 0f) * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator(progress = { progress ?: 0f }, color = C.Accent, modifier = Modifier.fillMaxWidth())
                }
                needsPermission -> {
                    Text(
                        t("First allow Cinemana TV to install updates: on the next screen turn it on, press Back, then choose Install again."),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TvButton(t("Open setting"), modifier = Modifier.focusRequester(first).focusProperties { left = FocusRequester.Cancel }, primary = true) {
                            Updater.openInstallPermission(context)
                        }
                        TvButton(t("Install"), Icons.Default.SystemUpdate, Modifier.focusProperties { right = FocusRequester.Cancel }) { start() }
                    }
                }
                else -> {
                    error?.let { Text(it, color = Color(0xFFFF6B6B), style = MaterialTheme.typography.bodyMedium) }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TvButton(
                            t("Install"), Icons.Default.SystemUpdate,
                            Modifier.focusRequester(first).focusProperties { left = FocusRequester.Cancel; up = FocusRequester.Cancel; down = FocusRequester.Cancel },
                            primary = true,
                        ) { start() }
                        TvButton(
                            t("Later"),
                            modifier = Modifier.focusProperties { right = FocusRequester.Cancel; up = FocusRequester.Cancel; down = FocusRequester.Cancel },
                        ) { UpdateUi.showing = false }
                    }
                }
            }
        }
    }
}
