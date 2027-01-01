package com.cinematv.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.cinematv.app.data.repo.AuthRepository
import com.cinematv.app.perf.Perf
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
        if (Perf.on) Perf.appStarted()
        CrashReport.install(this)
        stores = Stores(this)
        auth = AuthRepository(stores)
        network = Network(stores) { failed -> auth.refresh(failed) }
        auth.network = network
        repo = CinemanaRepository(network, stores, auth, cacheDir, filesDir)
        warmUp()
    }

    /**
     * Quietly gets things ready while the app starts (Home loads its own rows): the watch history and
     * the classes used by the player, so the first moves around the app don't stutter.
     */
    private fun warmUp() {
        // The typeface (one file, its weights set from it), read here in the background: the first screen's words
        // don't wait for it (Android keeps a loaded font, so the screens find it ready). Older TVs use their own.
        appScope.launch {
            if (android.os.Build.VERSION.SDK_INT >= 26) attempt { resources.getFont(R.font.google_sans) }
        }
        appScope.launch {
            // the connections' clients are made here, in the background (the first screen never waits for them)
            attempt { network.cinemana; network.mediaHttp }
            HomeReady.await()          // (Home asks for the history itself, from the TV's copy)
            attempt { if (stores.cachedSession != null) repo.library.watchedServer() }
        }
        // Settings → Pictures follow the saved settings; the cards' saved pictures are ready for the first cards
        appScope.launch { stores.settings.collect { com.cinematv.app.ui.components.PictureSettings.apply(it) } }
        appScope.launch {
            // (the cards still without a picture are completed behind everything else: never while a video plays)
            repo.backdrops.cards.quiet = com.cinematv.app.ui.components.PosterWarmer::quietMoment
            attempt { repo.backdrops.loadSaved() }
        }
        // … and Home's saved rows, read while the window is being made
        if (auth.isLoggedIn) appScope.launch { attempt { repo.catalog.cachedHome() } }
        // Continue watching's episode names and pictures from the last time: its cards have them at once
        appScope.launch { attempt { repo.episodeLooks.readKeptLooks() } }
        // (once: the qualities kept for shows from before 1.50 are cleared: titles start at their highest)
        appScope.launch { HomeReady.await(); attempt { stores.clearShowQualitiesOnce() } }
        // the videos kept on the TV: opened once Home is there, so the first video doesn't wait for it
        appScope.launch { HomeReady.await(); com.cinematv.app.player.MediaCache.warm() }
        // changes made without internet (history, My List) go to Cinemana now, and whenever the
        // connection comes back
        appScope.launch { kotlinx.coroutines.delay(5_000); attempt { repo.library.flushOutbox() } }
        // another account signed in (or none): what's held of the one before goes (see CinemanaRepository.accountChanged)
        appScope.launch { stores.accounts.owner.collect { o -> if (o != null) repo.accountChanged(o) } }
        // Shabakaty ended the sign-in itself: the screen says so (the account's Continue watching went with it)
        appScope.launch {
            auth.signInEnded.collect {
                com.cinematv.app.ui.components.Toaster.error(com.cinematv.app.ui.t(SIGN_IN_ENDED), 8_000L)
            }
        }
        // what was watched couldn't be written to the TV's storage, through every try again: said once (see AccountStore)
        appScope.launch {
            stores.accounts.trouble.collect {
                com.cinematv.app.ui.components.Toaster.error(com.cinematv.app.ui.t(SAVE_TROUBLE), 8_000L)
            }
        }
        runCatching {
            getSystemService(android.net.ConnectivityManager::class.java)?.registerNetworkCallback(
                android.net.NetworkRequest.Builder().addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),
                object : android.net.ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: android.net.Network) {
                        // what couldn't load is asked again (lists, pages: see Connection)
                        com.cinematv.app.data.repo.Connection.cameBack()
                        appScope.launch { kotlinx.coroutines.delay(3_000); attempt { repo.library.flushOutbox() } }
                    }
                },
            )
        }
        appScope.launch {
            HomeReady.await()
            attempt {
                Class.forName("androidx.media3.exoplayer.ExoPlayer")
                Class.forName("androidx.media3.ui.PlayerView")
                Class.forName("com.cinematv.app.player.PlayerViewModel")
            }
        }
    }

    /**
     * A TV short of memory (Android says so, or gives the app little): fewer pictures are kept in memory, and
     * fewer fetched ahead at once. Nothing else changes.
     */
    val lowMemory: Boolean by lazy {
        val am = getSystemService(android.app.ActivityManager::class.java)
        am != null && (am.isLowRamDevice || am.memoryClass <= 128)
    }

    /** The cards' pictures (posters, episode pictures, photos). Big backgrounds use [bigPictures]. */
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient { network.mediaHttp }
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(if (lowMemory) 0.16 else 0.22).build() }
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("images")).maxSizeBytes(220L * 1024 * 1024).build() }
        // a picture coming over the network fades in; one already on the TV shows at once (a fade there
        // only looked like a picture still loading)
        .transitionFactory(NetworkFade(180))
        // Posters in the lighter 16-bit format where it looks the same: half the memory, faster to decode.
        .allowRgb565(true)
        // Cinemana's image server sends no-cache headers; images never change, so keep them anyway.
        .respectCacheHeaders(false)
        .components { add(com.cinematv.app.ui.components.PictureLoads.counted); add(com.cinematv.app.ui.components.PictureLoads.Shared("cards")) }
        .apply { if (Perf.on) eventListenerFactory(Perf.pictures("Cards")) }
        .build()

    /**
     * Big background pictures (full size, often 4K files): their own downloads, memory and space on
     * the TV, so a few backgrounds never push the posters out of the TV's copies or hold them up.
     */
    val bigPictures: ImageLoader by lazy {
        bigMade = true
        coil.Coil.imageLoader(this).newBuilder()
            .okHttpClient { network.bigPicturesHttp }
            .components { add(com.cinematv.app.ui.components.PictureLoads.counted); add(com.cinematv.app.ui.components.PictureLoads.Shared("big")) }
            .memoryCache { MemoryCache.Builder(this).maxSizePercent(if (lowMemory) 0.07 else 0.10).build() }
            .diskCache { DiskCache.Builder().directory(cacheDir.resolve("images-big")).maxSizeBytes(300L * 1024 * 1024).build() }
            .apply { if (Perf.on) eventListenerFactory(Perf.pictures("Backgrounds")) }
            .build()
    }

    @Volatile private var bigMade = false

    /**
     * Android asks for memory back: with the app hidden, the big backgrounds kept in memory go (they come
     * back from the TV's copies in a moment); the cards' are trimmed by the picture loader itself.
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN && bigMade) runCatching { bigPictures.memoryCache?.clear() }
    }

    /** Cards' pictures fetched ahead of time: kept with the cards' copies, downloaded in the slow lane. */
    val aheadPictures: ImageLoader by lazy {
        coil.Coil.imageLoader(this).newBuilder().okHttpClient { network.aheadHttp }
            .components { add(com.cinematv.app.ui.components.PictureLoads.Shared("cards", ahead = true)) }
            .apply { if (Perf.on) eventListenerFactory(Perf.pictures("Made ahead")) }.build()
    }

    companion object {
        lateinit var instance: CinemaApp; private set
    }
}

/** Fades in only pictures that came over the network (not those kept on the TV). */
private class NetworkFade(ms: Int) : coil.transition.Transition.Factory {
    private val fade = coil.transition.CrossfadeTransition.Factory(ms)
    override fun create(target: coil.transition.TransitionTarget, result: coil.request.ImageResult): coil.transition.Transition =
        if (result is coil.request.SuccessResult && result.dataSource == coil.decode.DataSource.NETWORK) fade.create(target, result)
        else coil.transition.Transition.Factory.NONE.create(target, result)
}

/** What the screen says when Shabakaty itself ends the sign-in (see [com.cinematv.app.data.repo.AuthRepository.signInEnded]). */
const val SIGN_IN_ENDED = "Your Shabakaty sign-in has ended. Sign in again to see your Continue watching and lists."

/** What the screen says when what was watched can't be written to the TV's storage (see [com.cinematv.app.data.repo.AccountStore.trouble]). */
const val SAVE_TROUBLE = "The TV couldn't save what you watched: its storage may be full."
