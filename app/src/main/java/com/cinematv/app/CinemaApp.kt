package com.cinematv.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.cinematv.app.data.repo.AuthRepository
import com.cinematv.app.data.repo.CinemanaRepository
import com.cinematv.app.data.repo.Network
import com.cinematv.app.data.repo.Stores
import com.cinematv.app.ui.screens.CrashReport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Tiny service locator – keeps the project free of a DI framework. */
class CinemaApp : Application(), ImageLoaderFactory {
    lateinit var stores: Stores; private set
    lateinit var auth: AuthRepository; private set
    lateinit var network: Network; private set
    lateinit var repo: CinemanaRepository; private set
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        instance = this
        CrashReport.install(this)
        stores = Stores(this)
        auth = AuthRepository(stores)
        network = Network(stores) { failed -> auth.refresh(failed) }
        auth.network = network
        repo = CinemanaRepository(network, stores, auth, cacheDir)
        warmUp()
    }

    /**
     * Quietly gets things ready while the app starts (Home loads its own rows): the watch history and
     * the classes used by the player, so the first moves around the app don't stutter.
     */
    private fun warmUp() {
        appScope.launch {
            runCatching { if (stores.cachedSession != null) repo.watchedServer() }
        }
        // Settings → Pictures follow the saved settings; saved sharp posters are ready for the first cards
        appScope.launch { stores.settings.collect { com.cinematv.app.ui.components.PictureSettings.apply(it) } }
        appScope.launch { runCatching { repo.backdrops.loadPosters() } }
        appScope.launch {
            runCatching {
                Class.forName("androidx.media3.exoplayer.ExoPlayer")
                Class.forName("androidx.media3.ui.PlayerView")
                Class.forName("com.cinematv.app.player.PlayerViewModel")
            }
        }
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient { network.mediaHttp }
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.25).build() }
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("images")).maxSizeBytes(300L * 1024 * 1024).build() }
        .crossfade(180)
        // Posters in the lighter 16-bit format where it looks the same: half the memory, faster to decode.
        .allowRgb565(true)
        // Cinemana's image server sends no-cache headers; images never change, so keep them anyway.
        .respectCacheHeaders(false)
        .build()

    companion object {
        lateinit var instance: CinemaApp; private set
    }
}
