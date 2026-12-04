package com.cinematv.app.ui.screens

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

    /** The error, where in the app it happened, and the version. */
    private fun summary(error: Throwable): String {
        val root = generateSequence(error) { it.cause }.last()
        val where = (root.stackTrace.firstOrNull { it.className.startsWith("com.cinematv") }
            ?: error.stackTrace.firstOrNull { it.className.startsWith("com.cinematv") }
            ?: root.stackTrace.firstOrNull())
            ?.let { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }.orEmpty()
        return buildString {
            append(root::class.java.simpleName).append(": ").append(root.message.orEmpty().take(160)).append('\n')
            append(where).append('\n')
            append("v").append(BuildConfig.VERSION_NAME).append('\n')
            append(error.stackTraceToString().take(4000))
        }
    }
}

@Composable
fun CrashNotice() {
    val report = CrashReport.report ?: return
    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.activity.compose.BackHandler { CrashReport.dismiss(context) }
    val lines = report.lines()
    AppDialog(
        t("Cinemana closed unexpectedly"),
        subtitle = t("A photo of this screen helps fix it."),
        actions = listOf(DialogAction(t("OK"), Icons.Default.Check) { CrashReport.dismiss(context) }),
        body = {
            Column(Modifier.fillMaxWidth()) {
                lines.take(3).forEach {
                    Text(it, color = C.TextDim, fontSize = 13.sp, maxLines = 3, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
    )
}
