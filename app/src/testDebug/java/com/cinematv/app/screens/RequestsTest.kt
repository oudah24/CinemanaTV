package com.cinematv.app.screens

import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cinematv.app.CinemaApp
import com.cinematv.app.data.api.CinemanaApi
import com.cinematv.app.data.model.Category
import com.cinematv.app.data.model.HomeGroups
import com.cinematv.app.data.model.TranscodedFile
import com.cinematv.app.data.model.UserList
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.model.VideoGroup
import com.cinematv.app.data.repo.Behind
import com.cinematv.app.data.repo.Session
import com.cinematv.app.ui.screens.BrowseViewModel
import com.cinematv.app.ui.screens.HomeViewModel
import com.cinematv.app.ui.screens.Load
import com.cinematv.app.ui.screens.PagedViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.time.Duration
import java.util.Collections
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.startCoroutineUninterceptedOrReturn

/** 1.67's Stage D: what Cinemana is asked for, by a Cinemana made up here that counts it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class RequestsTest {
    private val app get() = CinemaApp.instance
    /** What was asked for, in order: the call's name and its first word. */
    private val asked = Collections.synchronizedList(ArrayList<String>())
    /** What each call answers (after a moment); none: a failure. */
    private var answer: suspend (call: String, args: List<Any?>) -> Any? = { _, _ -> throw java.io.IOException("nothing here") }

    @Suppress("UNCHECKED_CAST")
    @Before fun madeUpCinemana() {
        val api = Proxy.newProxyInstance(CinemanaApi::class.java.classLoader, arrayOf(CinemanaApi::class.java)) { _, method, args ->
            val given = args.orEmpty().dropLast(1)
            asked += method.name + given.firstOrNull()?.let { " $it" }.orEmpty()
            val block: suspend () -> Any? = { answer(method.name, given) }
            block.startCoroutineUninterceptedOrReturn(args!!.last() as Continuation<Any?>)
        } as CinemanaApi
        val field = com.cinematv.app.data.repo.Network::class.java.getDeclaredField("cinemana\$delegate").apply { isAccessible = true }
        field.set(app.network, lazyOf(api))
    }

    private fun count(what: String) = synchronized(asked) { asked.count { it == what } }

    /** Lets everything go on, the screen's thread with it, until [done] (or for [ms], without). */
    private fun goOn(ms: Long = 20_000, done: () -> Boolean = { false }) {
        val until = System.currentTimeMillis() + ms
        while (!done() && System.currentTimeMillis() < until) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(5)); Thread.sleep(5) }
    }
    private fun <T> away(block: suspend CoroutineScope.() -> T): T {
        val work = CoroutineScope(Dispatchers.IO).async(block = block)
        goOn { work.isCompleted }
        assertTrue("done in time", work.isCompleted)
        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        return work.getCompleted()
    }

    private val season = List(3) { Video(nb = "90${it + 1}", enTitle = "Episode ${it + 1}", season = "1", episodeNummer = "${it + 1}", rootSeries = "900", kind = "2") }

    @Test fun aShowsEpisodesWantedByAllAtOnceAreAskedForOnce() {
        answer = { call, _ -> delay(150); if (call == "seasons") season else throw java.io.IOException(call) }
        val lists = away { List(4) { async { app.repo.catalog.episodes("900") } }.awaitAll() }
        lists.forEach { assertEquals(listOf("901", "902", "903"), it.map { e -> e.id }) }
        assertEquals(1, count("seasons 900"))
        // a check for new ones asks again, whatever is held
        away { app.repo.catalog.episodes("900", force = true) }
        assertEquals(2, count("seasons 900"))
    }

    @Test fun whoWaitedForARequestThatFailedAsksItself() {
        var tries = 0
        answer = { _, _ -> delay(100); if (tries++ == 0) throw java.io.IOException("cut off") else season }
        val got = away { List(2) { async { runCatching { app.repo.catalog.episodes("910") } } }.awaitAll() }
        assertEquals("one of them failed, the other asked again", listOf(false, true), got.map { it.isSuccess }.sorted())
    }

    @Test fun playTakesTheFilesItsPageIsAskingFor() {
        answer = { _, _ -> delay(150); listOf(TranscodedFile(resolution = "1080p", videoUrl = "https://files.test/1.mp4")) }
        away { List(2) { async { app.repo.catalog.readyStreams("920") } }.awaitAll() }
        assertEquals(1, count("transcodedFiles 920"))
        // (an address that stopped working is asked for again)
        away { app.repo.catalog.streams("920") }
        assertEquals(2, count("transcodedFiles 920"))
    }

    @Test fun genresThatDidntComeAreAskedForAgainAndSharedByMoviesAndSeries() {
        var tries = 0
        answer = { call, _ -> if (call == "categories") { if (tries++ == 0) throw java.io.IOException("no connection") else listOf(Category(nb = "1", enTitle = "Drama")) } else emptyList<Video>() }
        val movies = BrowseViewModel("1")
        goOn { movies.categories.value.isNotEmpty() }
        assertEquals(listOf("Drama"), movies.categories.value.map { it.enTitle })
        val series = BrowseViewModel("2")
        goOn { series.categories.value.isNotEmpty() }
        assertEquals("the same ones, not asked for again", 2, count("categories"))
    }

    @Test fun aListOpenedForTheFirstTimeIsAskedForOnce() {
        var loads = 0
        val list = PagedViewModel({ p -> loads++; delay(100); if (p == 1) season else emptyList() })
        list.shown()                                             // its page comes on, as the list is being asked for
        goOn { list.state.value is Load.Ok }
        assertEquals(1, loads)
        assertEquals(3, list.items.value.size)
        list.shown()                                             // the page again, later: a fresh copy
        goOn(400)
        assertEquals(2, loads)
    }

    /** The parental level changed while Home was loading: what was asked for before never lands over the new rows. */
    @Test fun homesNewestLoadIsTheOneShown() {
        fun rows(level: Any?) = HomeGroups(listOf(VideoGroup(groupsID = "g$level", title = "Level $level", content = listOf(Video(nb = "7$level", enTitle = "T", kind = "1")))))
        answer = { call, args ->
            if (call == "homeGroups") { delay(if (args[1] == "3") 50 else 700); rows(args[1]) } else emptyList<Any>()
        }
        val home = HomeViewModel()
        home.onSettings("before")
        goOn { asked.any { it.startsWith("homeGroups") } }
        away { app.stores.updateSettings { it.copy(parentalLevel = "3") } }
        home.onSettings("after")
        fun shown() = (home.rows.value as? Load.Ok)?.data?.map { it.title }
        goOn { shown() != null }
        goOn(1_200)
        assertEquals(listOf("Level 3"), shown())
    }

    @Test fun whatNoOneWaitsForLeavesRoomForWhatIsOpened() {
        var now = 0; var most = 0
        away { List(24) { async { Behind.ask { synchronized(asked) { now++; most = maxOf(most, now) }; delay(20); synchronized(asked) { now-- } } } }.awaitAll() }
        assertEquals(Behind.AT_ONCE, most)
        assertEquals("places kept free", Behind.AT_ONCE + Behind.LEFT_FREE, app.network.okHttp.dispatcher.maxRequestsPerHost)
        // one that fails, or is let go, gives its place back
        away { repeat(Behind.AT_ONCE + 1) { runCatching { Behind.ask { throw java.io.IOException("x") } } } }
        away { Behind.ask { } }
    }

    /** The watch history kept on the TV (hundreds of titles) is never read on the screen's own thread. */
    @Test fun theWatchHistoryIsReadOffTheScreensThread() {
        away { app.stores.saveSession(Session("a", "r", Long.MAX_VALUE, "55", "Someone")) }
        answer = { call, _ -> delay(50); if (call == "userList") UserList(emptyList()) else throw java.io.IOException(call) }
        java.io.File(app.cacheDir, "watched_55.json").writeText(com.google.gson.Gson().toJson(season))
        var got: List<Video>? = null
        CoroutineScope(Dispatchers.Main.immediate).launch(start = CoroutineStart.UNDISPATCHED) { got = app.repo.library.watchedServer() }
        assertFalse("the screen's thread went on at once", got != null)
        goOn { got != null }
        assertEquals(listOf("901", "902", "903"), got?.map { it.id })
    }
}
