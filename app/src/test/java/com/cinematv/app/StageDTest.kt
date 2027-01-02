package com.cinematv.app

import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.EpisodeTitles
import com.cinematv.app.data.repo.ProgressEntry
import com.cinematv.app.ui.components.Quiet
import com.cinematv.app.ui.screens.filteredPages
import com.cinematv.app.ui.screens.latestByShow
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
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
import java.util.Collections

/** 1.67's Stage D, its plain parts (what's asked of Cinemana: RequestsTest). */
class StageDTest {
    private fun titles(vararg ids: Int) = ids.map { Video(nb = "$it", kind = if (it % 2 == 0) "1" else "2") }

    /** Movies or Series in one language, on a bad connection: the page that failed is read again with those before it. */
    @Test fun `a page that fails takes none of the titles found before it along`() = runBlocking {
        var fails = true
        val pages = listOf(titles(2, 3), titles(4, 5), titles(6, 8), emptyList())
        suspend fun read(from: Int) = filteredPages(from, keep = { !it.isSeries }) { n -> if (n == 2 && fails) throw java.io.IOException("cut off") else pages[n] }
        assertTrue(runCatching { read(0) }.isFailure)
        fails = false
        val (found, next) = read(0)
        assertEquals(listOf("2", "4", "6", "8"), found.map { it.id })
        assertEquals("goes on after the last page read", 4, next)
    }

    @Test fun `a long stretch without one is left after eight pages, to go on later`() = runBlocking {
        val (found, next) = filteredPages(3, keep = { false }) { titles(1) }
        assertEquals(0 to 11, found.size to next)
    }

    /** What History's cards say comes from one look through all that's kept, and is what each card's own look found. */
    @Test fun `each show's current episode is found once for all cards`() {
        fun e(id: String, show: String?, at: Long, pos: Long = 300_000L, next: Boolean = false) =
            ProgressEntry(videoId = id, positionMs = pos, durationMs = if (next) 0L else 1_200_000L, updatedAt = at, seriesId = show, upNext = next)
        val all = listOf(e("a1", "a", 10), e("a2", "a", 30), e("a3", "a", 20, next = true), e("b1", "b", 5, next = true), e("film", null, 99)).associateBy { it.videoId }
        val latest = latestByShow(all)
        for (show in listOf("a", "b", "c"))
            assertEquals(show, all.values.filter { it.seriesId == show && it.standsForShow() }.maxByOrNull { it.updatedAt }, latest[show])
    }

    /** The TV asleep: background work waits for the screen, and goes on once it's back. */
    @Test fun `work waits while the app is away and goes on when it's back`() = runBlocking {
        var went = false
        Quiet.hidden = true
        try {
            val work = launch { Quiet.untilShown(); went = true }
            delay(100)
            assertFalse(went)
            Quiet.hidden = false
            work.join()
            assertTrue(went)
            Quiet.untilShown()                                 // (on screen: no wait)
        } finally { Quiet.hidden = false }
    }

    /** The highlight moved on while a show's episodes were looked up: the lookup goes on, and the next one who wants it shares it. */
    @Test fun `a lookup on TVmaze is shared after the first one who wanted it has left`() = runBlocking {
        val asked = Collections.synchronizedList(ArrayList<String>())
        val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val url = chain.request().url
            asked += url.encodedPath
            Thread.sleep(150)
            val body = if (url.encodedPath.endsWith("/episodes")) """[{"season":1,"number":1,"name":"First","airdate":"2020-01-01"}]"""
                else """{"id":77,"name":"Long Road","premiered":"2020-01-01","language":"English","externals":{"imdb":null,"thetvdb":null}}"""
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body.toResponseBody("application/json".toMediaType())).build()
        }).build()
        val tv = EpisodeTitles(http, null)
        val show = Video(nb = "70", enTitle = "Long Road", year = "2020", kind = "2")
        val eps = listOf(Video(nb = "71", season = "1", episodeNummer = "1", rootSeries = "70", kind = "2"))
        val first = launch { tv.forShow(show, eps) }
        delay(60)
        first.cancelAndJoin()
        tv.forShow(show, eps)
        assertEquals("$asked", asked.distinct(), asked.toList())
    }
}
