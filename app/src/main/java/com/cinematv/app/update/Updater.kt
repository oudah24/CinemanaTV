package com.cinematv.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.cinematv.app.BuildConfig
import com.cinematv.app.CinemaApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File

data class UpdateInfo(val versionCode: Int, val build: Int, val apkUrl: String, val notes: String)

/**
 * Built-in updates from the GitHub repository's Releases (published by the "Build APK" workflow,
 * tag "v<build number>"). The repository must be public for the app to see the releases.
 */
object Updater {
    const val REPO = "oudah24/CinemanaTV"
    private const val LATEST = "https://api.github.com/repos/$REPO/releases/latest"

    /** The newest release if it is newer than this app; null otherwise (or if GitHub can't be reached). */
    suspend fun check(): UpdateInfo? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url(LATEST).header("Accept", "application/vnd.github+json").build()
            CinemaApp.instance.network.mediaHttp.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@runCatching null
                val j = JSONObject(r.body!!.string())
                val build = j.optString("tag_name").removePrefix("v").toIntOrNull() ?: return@runCatching null
                val code = build + 100           // same formula as app/build.gradle.kts
                if (code <= BuildConfig.VERSION_CODE) return@runCatching null
                val assets = j.optJSONArray("assets") ?: return@runCatching null
                val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                    .firstOrNull { it.optString("name").endsWith(".apk") } ?: return@runCatching null
                UpdateInfo(code, build, apk.optString("browser_download_url"), j.optString("name"))
            }
        }.getOrNull()
    }

    /** Downloads the APK, reporting progress 0..1. */
    suspend fun download(info: UpdateInfo, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(CinemaApp.instance.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "CinemanaTV-${info.build}.apk")
        val req = Request.Builder().url(info.apkUrl).build()
        CinemaApp.instance.network.mediaHttp.newCall(req).execute().use { r ->
            if (!r.isSuccessful) error("Download failed (HTTP ${r.code})")
            val body = r.body!!
            val total = body.contentLength().takeIf { it > 0 } ?: -1L
            body.byteStream().use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var read = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        read += n
                        if (total > 0) onProgress((read.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
        }
        out
    }

    /** True when Android still needs "Install unknown apps" to be allowed for this app. */
    fun needsInstallPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(context: Context) {
        if (Build.VERSION.SDK_INT >= 26) runCatching {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    /** Opens Android's installer; the user confirms there. */
    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
