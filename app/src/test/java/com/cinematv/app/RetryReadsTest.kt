package com.cinematv.app

import com.cinematv.app.data.repo.AccountChanged
import com.cinematv.app.data.repo.RetryReads
import com.cinematv.app.player.LoadFailed
import com.cinematv.app.player.asking
import com.cinematv.app.player.emptyAnswer
import com.cinematv.app.player.failureName
import com.cinematv.app.player.triedAgain
import com.cinematv.app.ui.screens.friendly
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger

/**
 * On the way to the next episode the TV said "Can't reach Cinemana" (the owner, 24 Dec). Reads were tried again only
 * when they failed before their answer began; one that broke off while it came reached the page at once. Here a small
 * server on this computer cuts its answers off midway, and the real network library, the app's [RetryReads] and the
 * same JSON reading as the app's are run against it.
 */
class RetryReadsTest {
    /**
     * What the server does with each request in turn: "drop" hangs up without answering; "cut" sends half an answer
     * and hangs up; "empty" answers with nothing in it; "whole" answers.
     */
    private var script: List<String> = emptyList()
    private val requests = AtomicInteger()
    private lateinit var server: ServerSocket
    private lateinit var thread: Thread

    private val json = """[{"name":"S4 E10","url":"https://example.invalid/e10.mp4"}]"""

    @Before fun start() {
        server = ServerSocket(0, 50, java.net.InetAddress.getLoopbackAddress())
        thread = Thread {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                socket.use { s ->
                    val input = s.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                    var length = 0
                    while (true) {
                        val line = input.readLine() ?: return@use
                        if (line.isEmpty()) break
                        if (line.startsWith("Content-Length:", ignoreCase = true)) length = line.substringAfter(':').trim().toInt()
                    }
                    repeat(length) { input.read() }
                    val n = requests.getAndIncrement()
                    // "drop": hangs up before answering at all
                    if (script.getOrElse(n) { "whole" } == "drop") return@use
                    // "empty": answers, with nothing in it
                    val body = if (script.getOrElse(n) { "whole" } == "empty") ByteArray(0) else json.toByteArray()
                    val out = s.getOutputStream()
                    val head = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
                    out.write(head.toByteArray())
                    if (script.getOrElse(n) { "whole" } == "cut") out.write(body, 0, body.size / 2) else out.write(body)
                    out.flush()
                }
            }
        }.apply { isDaemon = true; start() }
    }

    @After fun stop() { server.close(); thread.join(2_000) }

    private fun base() = "http://127.0.0.1:${server.localPort}/"
    private val client = OkHttpClient.Builder().addInterceptor(RetryReads(pause = {})).build()

    interface Files {
        @GET("transcoddedFiles/id/1") suspend fun files(): List<Map<String, String>>
    }

    private fun files() = Retrofit.Builder().baseUrl(base()).client(client).addConverterFactory(GsonConverterFactory.create())
        .build().create(Files::class.java)

    @Test fun anAnswerCutOffMidwayIsAskedForAgain() = runBlocking {
        script = listOf("cut", "whole")
        val got = files().files()
        assertEquals("S4 E10", got.single()["name"])
        assertEquals("asked twice: the cut answer, then the whole one", 2, requests.get())
    }

    @Test fun twiceCutOffStillComesThrough() = runBlocking {
        script = listOf("cut", "cut", "whole")
        assertEquals("S4 E10", files().files().single()["name"])
        assertEquals(3, requests.get())
    }

    @Test fun itGivesUpAfterThreeTries() = runBlocking {
        script = listOf("cut", "cut", "cut", "whole")
        try {
            files().files()
            fail("three answers cut off: the page is told")
        } catch (e: java.io.IOException) {
            assertEquals("three tries, no more", 3, requests.get())
        }
    }

    @Test fun aRequestWithNoAnswerIsAskedForAgain() = runBlocking {
        script = listOf("drop", "whole")
        assertEquals("S4 E10", files().files().single()["name"])
        assertEquals(2, requests.get())
    }

    @Test fun aWriteIsNeverRepeated() {
        script = listOf("drop", "whole")
        val post = Request.Builder().url(base() + "addToList").post("id=1".toRequestBody("application/x-www-form-urlencoded".toMediaType())).build()
        try {
            client.newCall(post).execute().use { it.body!!.string() }
            fail("no answer: the caller is told")
        } catch (e: java.io.IOException) {
            assertEquals("a write goes once", 1, requests.get())
        }
    }

    @Test fun theLoadTriesAgainByItselfOnlyWhenTheConnectionFails() = runBlocking {
        var calls = 0
        // twice "can't reach", then it works
        val got = triedAgain(listOf(1L, 2L)) { calls++; if (calls < 3) throw java.io.IOException("reset") else "loaded" }
        assertEquals("loaded", got)
        assertEquals(3, calls)
        // its own refusals go through at once
        calls = 0
        try {
            triedAgain(listOf(1L, 2L)) { calls++; error("No playable files for this title") }
            fail()
        } catch (e: IllegalStateException) {
            assertEquals(1, calls)
        }
        // so does a request for another account
        calls = 0
        try {
            triedAgain(listOf(1L, 2L)) { calls++; throw AccountChanged() }
            fail()
        } catch (e: AccountChanged) {
            assertEquals(1, calls)
        }
        // and it gives up in the end: the failure reaches the page
        calls = 0
        try {
            triedAgain(listOf(1L, 2L)) { calls++; throw java.net.SocketTimeoutException("timeout") }
            fail()
        } catch (e: java.net.SocketTimeoutException) {
            assertEquals("once, then after each wait", 3, calls)
        }
    }

    /**
     * The owner's TV said "EOFException: End of input at line 1 column 1 path $" (24 Dec): that is what reading an answer
     * with nothing in it gives, here through the same network library and JSON reading as the app's. Cinemana answered;
     * there was nothing in it. The page says Cinemana isn't answering (not "check the connection") and which request.
     */
    @Test fun anEmptyAnswerIsCinemanasNotTheConnection() = runBlocking {
        script = listOf("empty", "empty", "empty")
        val failure = runCatching { asking("files") { files().files() } }.exceptionOrNull()
        assertTrue("$failure", failure is LoadFailed)
        assertTrue(emptyAnswer(failure!!))
        assertEquals("files · EOFException: End of input at line 1 column 1 path \$", failureName(failure))
        // a connection that failed isn't taken for an empty answer
        assertEquals(false, emptyAnswer(LoadFailed("files", java.net.SocketTimeoutException("timeout"))))
    }

    /**
     * No answer at all (the connection closed before Cinemana said anything) also has an EOFException inside it, from
     * reading the answer's first line: it isn't an empty answer, and nothing may say Cinemana sent one.
     */
    @Test fun noAnswerAtAllIsNotAnEmptyAnswer() = runBlocking {
        script = listOf("drop", "drop", "drop")
        val failure = runCatching { asking("files") { files().files() } }.exceptionOrNull()
        assertTrue("$failure", failure is LoadFailed)
        val inside = generateSequence(failure) { it.cause }.toList()
        assertTrue("the case asked about: an EOFException inside ($inside)", inside.any { it is java.io.EOFException })
        assertFalse(emptyAnswer(failure!!))
    }

    /**
     * A page that couldn't load says the same as the player: Cinemana's empty answer, and under it what failed, kept
     * left to right as one piece (in Arabic its "$" went to the line's other end: render 79).
     */
    @Test fun aPageSaysWhatCinemanaSent() {
        val empty = java.io.EOFException("End of input at line 1 column 1 path \$").friendly()
        assertEquals("Cinemana sent an empty answer. Try again in a moment.\n\u2066EOFException: End of input at line 1 column 1 path \$\u2069", empty)
        val cut = java.net.SocketException("Connection reset").friendly()
        assertEquals("Can't reach Cinemana. Check the connection and try again.\n\u2066SocketException: Connection reset\u2069", cut)
        // the app's own words stay one line
        assertEquals("Wrong password", IllegalStateException("Wrong password").friendly())
    }

    @Test fun eachRequestOfALoadNamesItself() = runBlocking {
        val failed = runCatching { asking<Unit>("details") { throw java.net.SocketTimeoutException("timeout") } }.exceptionOrNull()
        assertEquals("details · SocketTimeoutException: timeout", failureName(failed!!))
        // named once, not again by an outer step
        val twice = runCatching { asking<Unit>("load") { asking<Unit>("files") { throw java.io.EOFException() } } }.exceptionOrNull()
        assertEquals("files · EOFException", failureName(twice!!))
        // a request for another account, and the app's own refusals, go through as they are
        assertTrue(runCatching { asking<Unit>("files") { throw AccountChanged() } }.exceptionOrNull() is AccountChanged)
        assertTrue(runCatching { asking<Unit>("files") { error("No playable files for this title") } }.exceptionOrNull() is IllegalStateException)
    }

    @Test fun theErrorSaysWhatFailed() {
        assertEquals("SocketTimeoutException: timeout", failureName(java.net.SocketTimeoutException("timeout")))
        assertEquals("EOFException", failureName(java.io.EOFException()))
        // a long message is left out (it's for reporting, in a few words)
        assertEquals("UnknownHostException", failureName(java.net.UnknownHostException("Unable to resolve host \"cinemana.shabakaty.com\": No address")))
    }
}
