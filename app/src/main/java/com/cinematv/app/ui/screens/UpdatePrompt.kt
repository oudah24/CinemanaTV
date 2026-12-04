@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.cinematv.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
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
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.cinematv.app.BuildConfig
import com.cinematv.app.ui.components.TvButton
import com.cinematv.app.ui.t
import com.cinematv.app.ui.components.*
import com.cinematv.app.ui.theme.C
import com.cinematv.app.update.UpdateInfo
import com.cinematv.app.update.Updater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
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
        val result = runCatching { Updater.check() }
        checking = false
        val found = result.getOrNull()
        if (found != null) { info = found; showing = true }
        lastResult = when {
            found != null -> null
            result.isFailure -> t("Couldn't check for updates. Check the connection and try again.")
            else -> t("You have the latest version")
        }
    }
}

@Composable
fun UpdatePrompt() {
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { delay(4_000); UpdateUi.check(manual = false) }
    val info = UpdateUi.info
    if (!UpdateUi.showing || info == null || CrashReport.showing) return

    val context = LocalContext.current
    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var needsPermission by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    // Back closes the dialog, or stops a download that is running.
    BackHandler {
        if (job != null) { job?.cancel(); job = null; progress = null }
        else UpdateUi.showing = false
    }

    fun start() {
        if (Updater.needsInstallPermission(context)) { needsPermission = true; return }
        if (job != null) return
        needsPermission = false; error = null; progress = 0f
        job = scope.launch {
            try {
                val apk = Updater.download(info) { progress = it }
                progress = null
                runCatching { Updater.install(context, apk) }
                    .onSuccess { UpdateUi.showing = false }
                    .onFailure { error = t("Couldn't open the installer") }
            } catch (e: CancellationException) {
                progress = null
                throw e
            } catch (e: Throwable) {
                progress = null
                error = e.message?.let { t(it) } ?: t("Download failed")
            } finally {
                job = null
            }
        }
    }

    // Coming back from the "Install unknown apps" setting: if it was turned on, carry on by itself.
    LifecycleResumeEffect(needsPermission) {
        if (needsPermission && !Updater.needsInstallPermission(context)) start()
        onPauseOrDispose { }
    }

    // "What's new": the release notes, one short line per change.
    val notes = remember(info) {
        info.notes.lines().map { it.trim().removePrefix("-").removePrefix("*").removePrefix("•").trim() }
            .filter { it.isNotBlank() && !it.startsWith("#") }.take(7)
    }
    val actions = when {
        progress != null -> emptyList()
        needsPermission -> listOf(
            DialogAction(t("Open setting"), Icons.Default.Settings) { Updater.openInstallPermission(context) },
            DialogAction(t("Install"), Icons.Default.SystemUpdate) { start() },
        )
        else -> listOf(
            DialogAction(t("Install"), Icons.Default.SystemUpdate) { start() },
            DialogAction(t("Later"), Icons.Default.Schedule) { UpdateUi.showing = false },
        )
    }
    // the key forces fresh focus when the buttons change (permission step)
    key(needsPermission, progress == null) {
        AppDialog(
            t("Update available"),
            subtitle = "${BuildConfig.VERSION_NAME}  →  build ${info.build}",
            actions = actions,
            body = {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (notes.isNotEmpty() && progress == null && !needsPermission) {
                        Text(t("What's new"), style = MaterialTheme.typography.titleMedium)
                        notes.forEach { n ->
                            Row {
                                Text("•  ", color = C.Accent, style = MaterialTheme.typography.bodyMedium)
                                Text(n, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                            }
                        }
                    }
                    if (needsPermission) Text(
                        t("First allow Cinemana TV to install updates: on the next screen turn it on, press Back, then choose Install again."),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    progress?.let { pr ->
                        Text(t("Downloading…") + " ${(pr * 100).toInt()}%  ·  " + t("Back to cancel"), style = MaterialTheme.typography.bodyMedium)
                        LinearProgressIndicator(progress = { pr }, color = C.Accent, trackColor = C.SurfaceHi, modifier = Modifier.fillMaxWidth())
                    }
                    error?.let { Text(it, color = Color(0xFFFF6B6B), style = MaterialTheme.typography.bodyMedium) }
                }
            },
        )
    }
}
