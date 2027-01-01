package com.cinematv.app.screens

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil.ImageLoader
import coil.decode.DataSource
import coil.disk.DiskCache
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.cinematv.app.ui.components.PictureLoads
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** 1.67's Stage C with the real picture loader: whoever wants a picture at the same moment, it's downloaded once. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class SharedDownloadsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val picture = Fake::class.java.classLoader!!.getResource("art/" + PICTURE)!!.readBytes()
    private val downloads = AtomicInteger()

    /** The internet: a picture after a moment, or nothing there. */
    private val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
        downloads.incrementAndGet(); Thread.sleep(200)
        val there = "missing" !in chain.request().url.encodedPath
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(if (there) 200 else 404).message(if (there) "OK" else "Not Found")
            .body((if (there) picture else ByteArray(0)).toResponseBody("image/jpeg".toMediaType())).build()
    }).build()

    private val cards = ImageLoader.Builder(context).okHttpClient(http).respectCacheHeaders(false)
        .diskCache(DiskCache.Builder().directory(File(context.cacheDir, "shared-downloads")).maxSizeBytes(5_000_000).build())
        .components { add(PictureLoads.counted); add(PictureLoads.Shared("cards")) }.build()
    private val ahead = cards.newBuilder().components { add(PictureLoads.Shared("cards", ahead = true)) }.build()

    /** Away from the app's own thread, which goes on with its work meanwhile (the loader comes back to it). */
    private fun <T> done(block: suspend CoroutineScope.() -> T): T {
        val work: Deferred<T> = CoroutineScope(Dispatchers.IO).async(block = block)
        val until = System.currentTimeMillis() + 20_000
        while (!work.isCompleted && System.currentTimeMillis() < until) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(5) }
        assertTrue("done in time", work.isCompleted)
        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        return work.getCompleted()
    }

    private fun request(url: String) = ImageRequest.Builder(context).data(url).memoryCachePolicy(CachePolicy.DISABLED).size(64, 64).build()

    @Test fun aPictureWantedByAllAtOnceIsDownloadedOnce() {
        val url = "https://pictures.test/p/one.jpg"
        val results = done { (List(3) { async { cards.execute(request(url)) } } + List(2) { async { ahead.execute(request(url)) } }).awaitAll() }
        results.forEach { assertTrue("$it", it is SuccessResult) }
        assertEquals(1, downloads.get())
        assertEquals("the others from the TV's copy", 4, results.count { (it as SuccessResult).dataSource == DataSource.DISK })
        assertFalse("nothing on screen loads any more", PictureLoads.busy)
    }

    @Test fun aPictureKeptAheadIsOnTheTvForTheCard() {
        val url = "https://pictures.test/p/two.jpg"
        assertTrue(done { PictureLoads.keep(ahead, context, url) }); assertTrue("there already", done { PictureLoads.keep(ahead, context, url) })
        assertEquals(DataSource.DISK, (done { cards.execute(request(url)) } as SuccessResult).dataSource)
        assertEquals(1, downloads.get())
    }

    @Test fun oneThatIsntThereIsAskedForOnce() {
        val url = "https://pictures.test/p/missing.jpg"
        assertFalse(done { PictureLoads.keep(ahead, context, url) }); assertFalse(done { PictureLoads.keep(ahead, context, url) })
        assertEquals(1, downloads.get())
    }

    private companion object { const val PICTURE = "b06-teal.jpg" }
}
