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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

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
        stores = Stores(this)
        auth = AuthRepository(stores)
        network = Network(stores) { auth.refresh() }
        auth.network = network
        repo = CinemanaRepository(network, stores, auth, cacheDir)
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient { network.mediaHttp }
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.25).build() }
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("images")).maxSizeBytes(300L * 1024 * 1024).build() }
        .crossfade(220)
        // Cinemana's image server sends no-cache headers; images never change, so keep them anyway.
        .respectCacheHeaders(false)
        .build()

    companion object {
        lateinit var instance: CinemaApp; private set
    }
}
