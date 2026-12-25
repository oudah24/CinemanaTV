package com.cinematv.app.player

import com.cinematv.app.attempt

import android.net.Uri
import com.cinematv.app.CinemaApp
import com.cinematv.app.data.model.Subtitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.Charset

/** Fixes web addresses the API sometimes returns with spaces or without a scheme. */
internal fun cleanUrl(raw: String): String {
    var u = raw.trim().replace(" ", "%20")
    if (u.startsWith("//")) u = "https:$u"
    else if (!u.startsWith("http://") && !u.startsWith("https://") && !u.startsWith("file:")) u = "https://$u"
    return u
}

/**
 * Subtitle files kept on the TV, re-encoded as UTF-8 (many Arabic .srt files are Windows-1256, which
 * the player would show as gibberish). They're fetched ahead of time — the title page's Play, the next
 * episode while one plays — so subtitles show at once, and also without internet.
 */
object SubtitleFiles {
    private val app get() = CinemaApp.instance

    private fun file(sub: Subtitle) = File(app.cacheDir, "subs/${sub.url.hashCode()}.${sub.extension.ifBlank { "srt" }}")

    /** The file on the TV (downloaded first if need be); its web address when it can't be downloaded. */
    suspend fun local(sub: Subtitle): Uri? = withContext(Dispatchers.IO) {
        attempt {
            val file = file(sub)
            if (!file.exists()) {
                val bytes = app.network.mediaHttp.newCall(Request.Builder().url(cleanUrl(sub.url)).build()).execute().use { r ->
                    if (!r.isSuccessful) error("HTTP ${r.code}")
                    r.body!!.bytes()
                }
                file.parentFile?.mkdirs()
                // written aside, then put in place whole: never read half-written
                val part = File(file.path + ".part" + System.nanoTime())
                part.writeText(decode(bytes), Charsets.UTF_8)
                if (!part.renameTo(file)) { part.delete(); if (!file.exists()) error("not saved") }
            }
            Uri.fromFile(file)
        }.getOrElse { Uri.parse(cleanUrl(sub.url)) }
    }

    /** Downloads [subs] ahead (those already on the TV are skipped), quietly. */
    suspend fun warm(subs: List<Subtitle>) = coroutineScope {
        subs.filter { it.url.isNotBlank() && !file(it).exists() }.map { async { attempt { local(it) } } }.awaitAll()
    }

    private val warmed = LinkedHashSet<String>()

    /** The subtitles of the title [videoId] onto the TV before it's played (each title once in a while). */
    fun warmFor(videoId: String) {
        if (videoId.isBlank()) return
        synchronized(warmed) {
            if (!warmed.add(videoId)) return
            if (warmed.size > 200) warmed.remove(warmed.first())
        }
        app.appScope.launch(Dispatchers.IO) {
            val v = attempt { app.repo.catalog.info(videoId) }.getOrNull()
            if (v == null) { synchronized(warmed) { warmed.remove(videoId) }; return@launch }
            warm(v.subtitles)
        }
    }

    fun decode(bytes: ByteArray): String {
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) return String(bytes, Charsets.UTF_16LE).drop(1)
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) return String(bytes, Charsets.UTF_16BE).drop(1)
        val utf8 = runCatching {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        }.getOrNull()
        val text = utf8 ?: String(bytes, Charset.forName("windows-1256"))
        return text.removePrefix("\uFEFF")
    }
}
