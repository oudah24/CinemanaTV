package com.cinematv.app.ui.screens

import com.cinematv.app.ui.theme.linesFor
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import com.cinematv.app.BuildConfig
import com.cinematv.app.ui.components.AppDialog
import com.cinematv.app.ui.components.DialogAction
import com.cinematv.app.ui.t
import com.cinematv.app.ui.theme.C
import java.io.File

/**
 * If the app ever closes because of an error, the reason is written to a small file, and the next
 * start shows it once ("Cinemana closed unexpectedly" + one technical line), so a photo of the
 * screen tells exactly what broke.
 */
object CrashReport {
    private const val FILE = "last_crash.txt"
    var report by mutableStateOf<String?>(null)
        private set
    val showing: Boolean get() = report != null

    fun install(context: Context) {
        val file = File(context.filesDir, FILE)
        report = runCatching { file.takeIf { it.exists() }?.readText()?.takeIf { it.isNotBlank() } }.getOrNull()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { file.writeText(summary(error)) }
            previous?.uncaughtException(thread, error)
        }
    }

    fun dismiss(context: Context) {
        report = null
        runCatching { File(context.filesDir, FILE).delete() }
    }

    /**
     * The error, where in the app it happened (the app's own steps, up to three, as file:line), what caused
     * it, and the version; then the whole trace. The screen shows everything up to the version.
     */
    private fun summary(error: Throwable): String {
        val chain = generateSequence(error) { it.cause }.take(6).toList()
        val root = chain.last()
        val own = (root.stackTrace.filter { it.className.startsWith("com.cinematv") }
            .ifEmpty { error.stackTrace.filter { it.className.startsWith("com.cinematv") } }
            .ifEmpty { root.stackTrace.take(1) })
            .take(3)
        fun line(t: Throwable) = t::class.java.simpleName + ": " + t.message.orEmpty().replace('\n', ' ').take(160)
        return buildString {
            append(line(error)).append('\n')
            own.forEach { f ->
                append("at ").append(f.className.substringAfterLast('.')).append('.').append(f.methodName)
                    .append(" (").append(f.fileName ?: "?").append(':').append(f.lineNumber).append(")\n")
            }
            if (root !== error) append("caused by ").append(line(root)).append('\n')
            append("v").append(BuildConfig.VERSION_NAME).append('\n')
            append(error.stackTraceToString().take(6000))
        }
    }
}

@Composable
fun CrashNotice() {
    val report = CrashReport.report ?: return
    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.activity.compose.BackHandler { CrashReport.dismiss(context) }
    // up to the version line (older reports: their first three lines)
    val lines = report.lines().let { all ->
        val v = all.indexOfFirst { it.startsWith("v") && it.drop(1).firstOrNull()?.isDigit() == true }
        if (v in 0..7) all.take(v + 1) else all.take(3)
    }
    AppDialog(
        t("Cinemana closed unexpectedly"),
        subtitle = t("A photo of this screen helps fix it."),
        actions = listOf(DialogAction(t("OK"), Icons.Default.Check) { CrashReport.dismiss(context) }),
        body = {
            Column(Modifier.fillMaxWidth()) {
                lines.forEach {
                    Text(it, color = C.TextDim, maxLines = 3, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp).linesFor(it))
                }
            }
        },
    )
}
