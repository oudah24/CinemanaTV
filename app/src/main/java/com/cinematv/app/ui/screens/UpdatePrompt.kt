@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.cinematv.app.ui.screens

import com.cinematv.app.attempt
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.cinematv.app.BuildConfig
import com.cinematv.app.ui.Labels
import com.cinematv.app.ui.t
import com.cinematv.app.ui.components.*
import com.cinematv.app.ui.theme.C
import com.cinematv.app.update.UpdateInfo
import com.cinematv.app.update.Updater
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Shared by the launch check and Settings → "Check for updates". */
object UpdateUi {
    var info by mutableStateOf<UpdateInfo?>(null)
    var showing by mutableStateOf(false)
    var checking by mutableStateOf(false)
    var lastResult by mutableStateOf<String?>(null)   // shown in Settings after a manual check
    /** The check made when this window opened ([reset]). */
    internal var checkedThisWindow = false
    /**
     * A new window: checked again when it opens. The app stays in memory after Back closes it on Home, so until 1.65 a
     * second opening found the check done and never looked ("a check at each start" happened only after Android had
     * ended the app); the prompt shown then is shown again if the update is still there ([UiSession]).
     */
    internal fun reset() { checkedThisWindow = false; showing = false }

    /** What a check asks (tests only replace it: GitHub's answer, or none, as they need). */
    internal var checker: suspend () -> UpdateInfo? = { Updater.check() }

    /** When a check last found nothing newer (the app's own, not a window's). */
    internal var nothingNewAt: Long? = null
    private const val AGAIN_MS = 10 * 60_000L

    suspend fun check(manual: Boolean) {
        if (!manual && checkedThisWindow) return
        checkedThisWindow = true
        // (the window opened again minutes after a check that found nothing: GitHub isn't asked again yet)
        val now = System.nanoTime() / 1_000_000L
        if (!manual && nothingNewAt?.let { now - it < AGAIN_MS } == true) return
        checking = true
        // (cut short, as when Settings closes during a check: nothing is concluded, and "checking" ends; until 1.65 a
        // check cut short was taken for a failed one, and About then said it couldn't check)
        val result = try { attempt { checker() } } finally { checking = false }
        val found = result.getOrNull()
        if (found != null) { info = found; showing = true }
        nothingNewAt = if (found == null && result.isSuccess) now else null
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
    fun stop() { job?.cancel(); job = null; progress = null }
    // Back closes the dialog, or stops a download that is running.
    BackHandler {
        if (job != null) stop()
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
            } catch (e: Throwable) {
                progress = null
                com.cinematv.app.stopIfCancelled()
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

    val notes = remember(info) { releaseNotes(info.notes) }
    val actions = when {
        // while it downloads the pop-up keeps a button, so the highlight stays in it (never on the page behind)
        progress != null -> listOf(DialogAction(t("Stop download"), Icons.Default.Close) { stop() })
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
            if (info.testBuild) t("Test build available") else t("Update available"),
            subtitle = updateSubtitle(BuildConfig.VERSION_NAME, info),
            actions = actions,
            body = {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (notes.isNotEmpty() && progress == null && !needsPermission) WhatsNew(notes)
                    if (needsPermission) Text(
                        t("First allow Cinemana TV to install updates: on the next screen turn it on, press Back, then choose Install again."),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    progress?.let { pr ->
                        Text(t("Downloading…") + " \u2066${(pr * 100).toInt()}%\u2069", style = MaterialTheme.typography.bodyMedium)
                        LinearProgressIndicator(progress = { pr }, color = C.Accent, trackColor = C.SurfaceHi, modifier = Modifier.fillMaxWidth())
                    }
                    error?.let { Text(it, color = C.Error, style = MaterialTheme.typography.bodyMedium) }
                }
            },
        )
    }
}

/** "What's new": a release's notes, one short line per change (the list's dashes, headings and blank lines left out). */
fun releaseNotes(text: String): List<String> =
    text.lines().map { it.trim().removePrefix("-").removePrefix("*").removePrefix("•").trim() }
        .filter { it.isNotBlank() && !it.startsWith("#") }.take(20)

/** The line under the pop-up's title: this version → the build offered (a test build: "not a release"). */
fun updateSubtitle(current: String, info: UpdateInfo): String =
    "$current  →  build ${info.build}" + (if (info.testBuild) Labels.SEP + t("not a release") else "")

/** The notes as a list: each change after a dot, a long one wrapping under its own words. */
@Composable
fun WhatsNew(notes: List<String>) {
    Text(t("What's new"), style = MaterialTheme.typography.titleMedium)
    notes.forEach { n ->
        Row {
            Text("•  ", color = C.TextDim, style = MaterialTheme.typography.bodyMedium)
            Text(n, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
