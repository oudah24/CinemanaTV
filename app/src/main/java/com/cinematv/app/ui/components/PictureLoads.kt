package com.cinematv.app.ui.components

import android.graphics.drawable.ColorDrawable
import android.net.Uri
import coil.ImageLoader
import coil.decode.DecodeResult
import coil.decode.Decoder
import coil.fetch.Fetcher
import coil.intercept.Interceptor
import coil.request.CachePolicy
import coil.request.ErrorResult
import coil.request.ImageRequest
import coil.request.ImageResult
import coil.request.Options
import coil.request.SuccessResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * One at a time for each key: who comes while another is at it waits, and then does its own, finding what the first one
 * left. The first one failing or given up, the next takes its place. One with [patience] (ms) waits no longer than that.
 */
internal class OnePerKey {
    private val under = ConcurrentHashMap<String, CompletableDeferred<Unit>>()

    suspend fun <T> run(key: String, patience: Long = Long.MAX_VALUE, block: suspend () -> T): T {
        val until = if (patience == Long.MAX_VALUE) patience else System.nanoTime() / 1_000_000 + patience
        while (true) {
            val mine = CompletableDeferred<Unit>()
            val other = under.putIfAbsent(key, mine)
            if (other == null) {
                try { return block() } finally { under.remove(key, mine); mine.complete(Unit) }
            }
            if (until == Long.MAX_VALUE) { other.await(); continue }
            val left = until - System.nanoTime() / 1_000_000
            if (left <= 0 || withTimeoutOrNull(left) { other.await() } == null) return block()
        }
    }
}

/**
 * Pictures on their way, all loaders together (1.67, Stage C). A card, the pictures fetched ahead, the text reader and
 * the room's colour want the same picture within a moment of each other, each with a request of its own, and the picture
 * loader downloads it for each (the owner's TV: 51 of TMDB's pictures asked for again within a few minutes). Here the
 * second one waits for the first one's download and takes the TV's copy; what's in memory or on the TV waits for nothing.
 * And what's on screen is counted while it loads, so that what's fetched ahead can wait for it ([busy]).
 */
internal object PictureLoads {
    private val one = OnePerKey()
    private val onScreen = AtomicInteger(0)

    /** Pictures for what's on screen are loading. */
    val busy: Boolean get() = onScreen.get() > 0

    /** For a loader of pictures on screen: counts them while they load. */
    val counted = object : Interceptor {
        override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
            onScreen.incrementAndGet()
            try { return chain.proceed(chain.request) } finally { onScreen.decrementAndGet() }
        }
    }

    /**
     * The downloads of a loader whose copies are kept in [store] (two loaders with one store share theirs): the picture
     * loader's own way to get them, one at a time for each picture. It must be the first fetcher its loader is given (the
     * loader's own come after it). A picture on screen doesn't wait for long behind one fetched [ahead].
     */
    class Shared(private val store: String, private val ahead: Boolean = false) : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            if (data.scheme != "http" && data.scheme != "https") return null
            val own = imageLoader.components.newFetcher(data, options, imageLoader, 1)?.first ?: return null
            val key = options.diskCacheKey ?: data.toString()
            return Fetcher {
                if (onTv(imageLoader, key)) own.fetch()
                else one.run(store + key, if (ahead) Long.MAX_VALUE else PATIENCE_MS) { own.fetch() }
            }
        }
    }
    private const val PATIENCE_MS = 1_500L

    /** [url] is among [loader]'s copies on the TV (read from its storage: not on the screen's thread). */
    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    internal fun onTv(loader: ImageLoader, key: String): Boolean = loader.diskCache?.openSnapshot(key)?.use { true } == true

    /** Makes no picture of what came: it's only to be kept on the TV. */
    private val unmade = Decoder.Factory { _, _, _ -> Decoder { DecodeResult(ColorDrawable(0), false) } }

    /**
     * Has [url] among [loader]'s copies on the TV, downloaded if it isn't (never decoded: until 1.67 each picture fetched
     * ahead was, and let go). One that isn't there on the internet is left alone, as by the cards ([BrokenImages]).
     */
    suspend fun keep(loader: ImageLoader, context: android.content.Context, url: String): Boolean {
        if (withContext(Dispatchers.IO) { onTv(loader, url) }) return true
        if (url in BrokenImages) return false
        val result = loader.execute(ImageRequest.Builder(context).data(url).memoryCachePolicy(CachePolicy.DISABLED).decoderFactory(unmade).build())
        if (result is ErrorResult) BrokenImages.note(url, result.throwable)
        return result is SuccessResult
    }
}

/**
 * The cards to have ready next, as the highlight moves along a row of [count]: those coming into sight in the direction it
 * goes (from [was] to [now], the shorter way round: a row goes on from its last card to its first), [inSight] cards being on
 * screen from the highlight on. (While an arrow is held nothing is fetched ahead, so these are the ones where it stops.)
 */
internal fun comingCards(count: Int, was: Int, now: Int, inSight: Int = CARDS_IN_SIGHT): List<Int> {
    if (count <= inSight) return emptyList()
    val places = if (Math.floorMod(now - was, count) <= count / 2) now + inSight until now + inSight + CARDS_AHEAD else now - 1 downTo now - CARDS_AHEAD
    return places.map { Math.floorMod(it, count) }.distinct()
}

/** How many of a row's cards are on screen, from the highlighted one on. */
internal const val CARDS_IN_SIGHT = 5
private const val CARDS_AHEAD = 4
