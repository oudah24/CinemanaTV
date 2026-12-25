package com.cinematv.app.update

import com.cinematv.app.attempt

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.cinematv.app.BuildConfig
import com.cinematv.app.CinemaApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import okhttp3.Request
import org.json.JSONObject
import java.io.File

data class UpdateInfo(val versionCode: Int, val build: Int, val apkUrl: String, val notes: String, val testBuild: Boolean = false)

/**
 * Built-in updates from the GitHub repository's Releases (published by the "Build APK" workflow,
 * tag "v<build number>"). The repository must be public for the app to see the releases.
 */
object Updater {
    const val REPO = "oudah24/CinemanaTV"
    private const val LATEST = "https://api.github.com/repos/$REPO/releases/latest"
    /** The development build (a pre-release the Build APK workflow replaces with each push to dev: never "latest"). */
    private const val TEST_BUILD = "https://api.github.com/repos/$REPO/releases/tags/dev-build"

    /**
     * The newest release if it is newer than this app; null when this app is already the newest. With Settings →
     * About → Test builds on, the development build too, when it's newer still (for trying changes on the TV before
     * they're released; its notes say so). Throws when GitHub can't be reached, so a manual check can say so
     * instead of "up to date".
     */
    suspend fun check(): UpdateInfo? = withContext(Dispatchers.IO) {
        val release = fetch(LATEST, testBuild = false)
        val test = if (CinemaApp.instance.stores.settings.first().testBuilds) attempt { fetch(TEST_BUILD, testBuild = true) }.getOrNull() else null
        listOfNotNull(release, test).filter { it.versionCode > BuildConfig.VERSION_CODE }.maxByOrNull { it.versionCode }
    }

    /** The release at [url] (null: none published, or no APK in it). A release's build number is in its tag ("v175"), a test build's in its title. */
    private fun fetch(url: String, testBuild: Boolean): UpdateInfo? {
        val req = Request.Builder().url(url).header("Accept", "application/vnd.github+json").build()
        CinemaApp.instance.network.mediaHttp.newCall(req).execute().use { r ->
            if (r.code == 404) return null          // no release published yet
            if (!r.isSuccessful) error("HTTP ${r.code}")
            val j = JSONObject(r.body!!.string())
            val build = buildNumberOf(j.optString("tag_name"), j.optString("name"), testBuild) ?: return null
            val code = build + 100           // same formula as app/build.gradle.kts
            val assets = j.optJSONArray("assets") ?: return null
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk") } ?: return null
            // the release text is the "What's new" list (WHATS_NEW.md); the title is only a fallback
            val notes = j.optString("body").takeIf { it.isNotBlank() && it != "null" } ?: j.optString("name")
            return UpdateInfo(code, build, apk.optString("browser_download_url"), notes, testBuild)
        }
    }

    /** "v175" → 175 (a release); "Development build 180 (not a release)" → 180 (a test build). */
    internal fun buildNumberOf(tag: String, title: String, testBuild: Boolean): Int? =
        if (!testBuild) tag.removePrefix("v").toIntOrNull()
        else Regex("""Development build (\d+)""").find(title)?.groupValues?.get(1)?.toIntOrNull()

    /**
     * Downloads the APK, reporting progress 0..1 (whole percents only, so the dialog isn't redrawn
     * thousands of times). Written to a temporary file first, so a broken download is never installed.
     */
    suspend fun download(info: UpdateInfo, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(CinemaApp.instance.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "CinemanaTV-${info.build}.apk")
        val part = File(dir, "CinemanaTV-${info.build}.part")
        val req = Request.Builder().url(info.apkUrl).build()
        val call = CinemaApp.instance.network.mediaHttp.newCall(req)
        // Back in the dialog cancels the coroutine; this stops the blocked network read too.
        val job = coroutineContext[Job]
        val stop = job?.invokeOnCompletion { if (it != null) call.cancel() }
        try {
            call.execute().use { r ->
                if (!r.isSuccessful) error("Download failed (HTTP ${r.code})")
                val body = r.body!!
                val total = body.contentLength().takeIf { it > 0 } ?: -1L
                var read = 0L
                body.byteStream().use { input ->
                    part.outputStream().use { output ->
                        val buf = ByteArray(64 * 1024)
                        var shown = -1
                        while (true) {
                            ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            read += n
                            if (total > 0) {
                                val pct = ((read * 100) / total).toInt().coerceIn(0, 100)
                                if (pct != shown) { shown = pct; onProgress(pct / 100f) }
                            }
                        }
                    }
                }
                if (total > 0 && read < total) error("Download was interrupted, try again")
            }
            if (!part.renameTo(out)) error("Download failed")
        } catch (e: Throwable) {
            part.delete()
            throw e
        } finally {
            stop?.dispose()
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
