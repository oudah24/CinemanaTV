@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.cinematv.app.player

import android.net.Uri
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheWriter
import com.cinematv.app.CinemaApp
import com.cinematv.app.attempt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

/**
 * Reads one file's index onto the TV before the file is opened (a few MB; nothing plays until it's read): what Play on an
 * open title's page starts, and the quality playback is about to change to. One at a time: another file's stops the one
 * before, and the player stops it as it opens a file itself (what was read stays, and it goes on from there). If it
 * fails, the player simply reads the index itself.
 */
internal object IndexReader {
    private var job: Job? = null
    private var key = ""

    @Synchronized fun read(url: String, key: String) {
        if (key == this.key || !MediaCache.canKeep(url)) return
        stop()
        this.key = key
        job = CinemaApp.instance.appScope.launch {
            attempt {
                runInterruptible(Dispatchers.IO) {
                    if (MediaCache.lowOnSpace()) return@runInterruptible
                    val total = MediaCache.knownLength(key) ?: MediaCache.remoteLength(url)?.also { MediaCache.rememberLength(key, it) }
                        ?: return@runInterruptible
                    val at = MediaCache.indexOf(url, key, total) ?: return@runInterruptible
                    if (at.last - at.first >= INDEX_MAX) return@runInterruptible
                    val spec = DataSpec.Builder().setUri(Uri.parse(url)).setKey(key).setPosition(at.first)
                        .setLength(at.last - at.first + 1).setFlags(DataSpec.FLAG_ALLOW_CACHE_FRAGMENTATION).build()
                    CacheWriter(MediaCache.indexSource(), spec, null, null).cache()
                }
            }
        }
    }

    @Synchronized fun stop() {
        job?.cancel()
        job = null
        key = ""
    }
}
