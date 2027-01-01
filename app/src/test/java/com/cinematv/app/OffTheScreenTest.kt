package com.cinematv.app

import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.Backdrops
import com.cinematv.app.data.repo.Catalog
import com.cinematv.app.data.repo.EpisodeLooks
import com.cinematv.app.data.repo.EpisodeTitles
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.Executors

/** 1.67's Stage C: a show's episodes are lined up and named away from the thread that draws the screen. */
class OffTheScreenTest {
    /** A show's episodes that remember which threads read them. */
    private class Read(private val list: List<Video>) : AbstractList<Video>() {
        val by: MutableSet<String> = Collections.synchronizedSet(HashSet())
        override val size get() = list.size
        override fun get(index: Int): Video { by += Thread.currentThread().name; return list[index] }
    }

    /** A catalogue that's never asked anything here. */
    private fun noCatalog(): Catalog {
        val unsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        return unsafe.javaClass.getMethod("allocateInstance", Class::class.java).invoke(unsafe, Catalog::class.java) as Catalog
    }

    @Test fun `episode names asked for from the screen are worked out elsewhere`() {
        val screen = Executors.newSingleThreadExecutor { Thread(it, "the screen") }.asCoroutineDispatcher()
        val nothing = PictureLookupTest.FakeTmdb { null }.client
        val titles = EpisodeTitles(nothing, null)
        val looks = EpisodeLooks(null, noCatalog(), { Backdrops(nothing, null, titles) }, { titles })
        val eps = Read((1..30).map { Video(nb = "e$it", season = "1", episodeNummer = "$it") })
        try {
            runBlocking { withTimeout(20_000) { withContext(screen) { looks.episodeExtras(Video(nb = "1", enTitle = "A Show", kind = "2"), eps) } } }
            assertTrue("read at all", eps.by.isNotEmpty())
            assertFalse("${eps.by}", eps.by.any { it.startsWith("the screen") })
        } finally { screen.close() }
    }
}
