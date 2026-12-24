package com.cinematv.app

import com.cinematv.app.data.repo.AccountData
import com.cinematv.app.data.repo.AccountStore
import com.cinematv.app.data.repo.LegacyData
import com.cinematv.app.data.repo.Owner
import com.cinematv.app.data.repo.PendingChange
import com.cinematv.app.data.repo.ProgressEntry
import com.cinematv.app.data.repo.SafeFile
import com.cinematv.app.data.repo.SeriesWatch
import com.cinematv.app.data.repo.accountNamed
import com.cinematv.app.data.repo.claimUnclaimed
import com.cinematv.app.data.repo.combineMoved
import com.cinematv.app.data.repo.dueForCheck
import com.cinematv.app.data.repo.pruneSeriesWatch
import com.cinematv.app.data.repo.mergeProgress
import com.cinematv.app.data.repo.pruneProgress
import com.cinematv.app.data.repo.settleUnclaimed
import com.cinematv.app.data.repo.splitLegacy
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Each account's own things (places, history, alerts, hidden titles, searches, changes waiting for Cinemana) apart
 * from the others', and this TV's things from before 1.64 given to their owners without a guess.
 */
class AccountDataTest {
    private val min = 60_000L
    private val A = Owner.of("user-a")
    private val B = Owner.of("user-b")

    private fun place(id: String, pos: Long, dur: Long = 100 * min, updated: Long = 1, series: String? = null) =
        ProgressEntry(videoId = id, positionMs = pos, durationMs = dur, updatedAt = updated, title = id, seriesId = series)

    private fun tempDir(): File = File.createTempFile("accounts", "").let { it.delete(); it.mkdirs(); it.deleteOnExit(); it }

    private fun AccountStore.saveFor(owner: String, vararg e: ProgressEntry) = runBlocking {
        edit(owner) { it.copy(progress = mergeProgress(it.progress, e.asList())) }
    }

    @Test fun `the owner of an account is its user id, signed out is the guest`() {
        assertEquals("u:42", Owner.of("42"))
        assertEquals(Owner.GUEST, Owner.of(null))
        assertEquals(Owner.GUEST, Owner.of("  "))
        assertEquals("42", Owner.userOf("u:42"))
        assertNull(Owner.userOf(Owner.GUEST))
    }

    /** The owner's scenario: A half a film, signs out; B signs in and opens it; A signs back in. */
    @Test fun `each account keeps its own place - A half a film, B opens it, A comes back to A's place`() = runBlocking {
        val store = AccountStore(tempDir())
        store.show(A)
        store.saveFor(A, place("film", 50 * min))
        assertEquals(50 * min, store.data.value!!.progress.getValue("film").positionMs)

        store.show(Owner.GUEST)                                     // A signs out
        assertTrue("signed out sees none of A's", store.data.value!!.progress.isEmpty())

        store.show(B)                                               // B signs in and opens the same film
        assertNull("B doesn't get A's place", store.data.value!!.progress["film"])
        store.saveFor(B, place("film", 3 * min))

        store.show(A)                                               // A signs back in
        assertEquals("A's own place, untouched by B", 50 * min, store.data.value!!.progress.getValue("film").positionMs)
        store.show(B)
        assertEquals(3 * min, store.data.value!!.progress.getValue("film").positionMs)
    }

    @Test fun `a save for A that lands after B signed in goes to A, never to B`() = runBlocking {
        val store = AccountStore(tempDir())
        store.show(A)
        store.show(B)                                               // B signed in while A's player was closing
        store.saveFor(A, place("ep1", 20 * min))                    // A's player's last save lands now
        assertNull(store.data.value!!.progress["ep1"])
        assertEquals(20 * min, store.read(A).progress.getValue("ep1").positionMs)
    }

    @Test fun `history, alerts, hidden titles, searches and waiting changes are each account's`() = runBlocking {
        val store = AccountStore(tempDir())
        store.edit(A) {
            it.copy(
                historyLog = mapOf("v1" to 5L), seriesWatch = mapOf("s1" to SeriesWatch("s1", "Show", null, "e9", 9)),
                recentHidden = mapOf("s2" to 7L), searches = listOf("dune"),
                outbox = listOf(PendingChange(PendingChange.LIST, "v3", "1", true, "user-a", 9)),
            )
        }
        val b = store.read(B)
        assertEquals(AccountData(), b)
        val a = store.read(A)
        assertEquals(listOf("dune"), a.searches)
        assertEquals("user-a", a.outbox.single().user)
    }

    @Test fun `what's saved is read back by the next start, and each owner has a file of their own`() = runBlocking {
        val dir = tempDir()
        val first = AccountStore(dir)
        first.saveFor(A, place("film", 50 * min))
        first.saveFor(Owner.GUEST, place("cartoon", 5 * min))
        val second = AccountStore(dir)
        assertEquals(50 * min, second.read(A).progress.getValue("film").positionMs)
        assertEquals(5 * min, second.read(Owner.GUEST).progress.getValue("cartoon").positionMs)
        assertTrue(second.read(B).progress.isEmpty())
        assertTrue(File(dir, AccountStore.fileName(A)).exists())
        assertTrue(File(dir, "guest.json").exists())
        assertFalse(AccountStore.fileName(A) == AccountStore.fileName(B))
    }

    @Test fun `a damaged file is put aside and the copy before it is read`() = runBlocking {
        val dir = tempDir()
        val store = AccountStore(dir)
        store.saveFor(A, place("film", 10 * min))
        store.saveFor(A, place("film", 20 * min, updated = 2))      // the first copy is now the .bak
        val file = File(dir, AccountStore.fileName(A))
        file.writeText("{\"v\":1,\"owner\":\"u:user-a\",\"data\":{\"progress\":{\"fi")   // cut off mid-write
        val again = AccountStore(dir)
        assertEquals("the copy before", 10 * min, again.read(A).progress.getValue("film").positionMs)
        assertTrue("the damaged one is kept aside", dir.listFiles()!!.any { it.name.contains(".bad-") })
    }

    @Test fun `a safe file is never half written - the old copy stays until the new one is complete`() {
        val f = File(tempDir(), "x.json")
        val sf = SafeFile(f)
        sf.write("one")
        sf.write("two")
        assertEquals("two", sf.read { true })
        assertEquals("one", File(f.path + ".bak").readText())
        f.delete()                                                  // switched off between the two moves
        assertEquals("one", sf.read { true })
        assertNull(SafeFile(File(tempDir(), "none.json")).read { true })
    }

    // ------------------------------------------------------------------ from before 1.64

    private val legacy = LegacyData(
        progress = mapOf(
            "film" to place("film", 50 * min),
            "e5" to place("e5", 0, dur = 44 * min, series = "show"),             // "Mark as not watched"
            "e6" to place("e6", 12 * min, dur = 44 * min, series = "show"),
        ),
        historyLog = mapOf("film" to 100L),
        seriesWatch = mapOf("show" to SeriesWatch("show", "Show", null, "e6", 6)),
        recentHidden = mapOf("old" to 3L),
        searches = listOf("dune", "the bear"),
        outbox = listOf(
            PendingChange(PendingChange.WATCHED, "film", user = "user-a", at = 1),
            PendingChange(PendingChange.LIST, "x", "1", true, "user-b", 2),
        ),
    )

    @Test fun `one account known on this TV gets all of this TV's things - waiting changes each go to their own account`() {
        val out = splitLegacy(legacy, setOf("user-a"))
        val a = out.getValue(A)
        assertEquals(3, a.progress.size)
        assertEquals(listOf("dune", "the bear"), a.searches)
        assertEquals(mapOf("film" to 100L), a.historyLog)
        assertNull("nothing left in doubt", a.unclaimed)
        assertEquals("film", a.outbox.single().videoId)
        assertEquals("B's waiting change stays B's", "x", out.getValue(B).outbox.single().videoId)
        assertTrue(out.getValue(B).progress.isEmpty())
        assertNull(out[Owner.GUEST])
    }

    @Test fun `several accounts known - this TV's things stay with the TV, unclaimed, never given by a guess`() {
        val out = splitLegacy(legacy, setOf("user-a", "user-b"))
        val guest = out.getValue(Owner.GUEST)
        assertEquals(3, guest.progress.size)
        val u = guest.unclaimed!!
        assertEquals(setOf("film", "e5", "e6"), u.progress)
        assertEquals(listOf("dune", "the bear"), u.searches)
        assertTrue(out.getValue(A).progress.isEmpty())
        assertTrue(out.getValue(B).progress.isEmpty())
    }

    @Test fun `no account known - this TV's things stay with the TV, unclaimed`() {
        val out = splitLegacy(legacy.copy(outbox = emptyList()), emptySet())
        assertEquals(setOf(Owner.GUEST), out.keys)
        assertNotNull(out.getValue(Owner.GUEST).unclaimed)
    }

    @Test fun `a place at exactly 0 00 from before is read as Mark as not watched, a place under way stays as it was`() {
        val a = splitLegacy(legacy, setOf("user-a")).getValue(A)
        assertTrue(a.progress.getValue("e5").unwatched)
        assertFalse(a.progress.getValue("e6").unwatched)
        assertFalse(a.progress.getValue("film").unwatched)
    }

    /** The settings file's own JSON as 1.63 wrote it (Gson, the fields of then): read and moved whole. */
    @Test fun `places written by 1_63 are read and moved without losing any`() {
        val json = """{"film":{"videoId":"film","positionMs":3000000,"durationMs":6000000,"updatedAt":1798142400000,"title":"Red Season",""" +
            """"image":"https://x/p.jpg","season":0,"episode":0,"upNext":false,"session":17,"kept":false},""" +
            """"e7":{"videoId":"e7","positionMs":0,"durationMs":0,"updatedAt":1798142400001,"title":"Neon Tide","seriesId":"s1","season":1,"episode":7,"upNext":true,"session":0,"kept":false}}"""
        val type = object : TypeToken<Map<String, ProgressEntry>>() {}.type
        val read: Map<String, ProgressEntry> = Gson().fromJson(json, type)
        val a = splitLegacy(LegacyData(progress = read), setOf("user-a")).getValue(A)
        assertEquals(2, a.progress.size)
        val film = a.progress.getValue("film")
        assertEquals(3_000_000L, film.positionMs)
        assertTrue(film.isInProgress)
        assertEquals(0L, film.run)                                // from before 1.64
        assertTrue(a.progress.getValue("e7").upNext)
        // and through the new file and back
        val back = runBlocking {
            val dir = tempDir()
            AccountStore(dir).replace(A, a)
            AccountStore(dir).read(A)
        }
        assertEquals(a, back)
    }

    @Test fun `a move cut short and done again keeps what's there already`() {
        val existing = AccountData(progress = mapOf("film" to place("film", 60 * min, updated = 9)), searches = listOf("x"))
        val moved = splitLegacy(legacy, setOf("user-a")).getValue(A)
        val both = combineMoved(existing, moved)
        assertEquals(60 * min, both.progress.getValue("film").positionMs)
        assertEquals(3, both.progress.size)
        assertEquals(listOf("x", "dune", "the bear"), both.searches)
    }

    // ------------------------------------------------------------------ the guest's unclaimed things

    @Test fun `asked for, the unclaimed things become the account's - its own places win, the guest's own stay the guest's`() {
        val guest = splitLegacy(legacy.copy(outbox = emptyList()), setOf("user-a", "user-b")).getValue(Owner.GUEST)
            .let { g -> g.copy(progress = g.progress + ("cartoon" to place("cartoon", 5 * min))) }   // watched signed out since
        val account = AccountData(progress = mapOf("film" to place("film", 80 * min, updated = 50)))
        val (a, g) = claimUnclaimed(guest, account)
        assertEquals("the account's own place wins", 80 * min, a.progress.getValue("film").positionMs)
        assertTrue(a.progress.containsKey("e6"))
        assertEquals(mapOf("film" to 100L), a.historyLog)
        assertEquals(setOf("cartoon"), g.progress.keys)
        assertNull(g.unclaimed)
        assertTrue(g.historyLog.isEmpty())
    }

    @Test fun `what the guest changes of the unclaimed things becomes the guest's own`() {
        val before = splitLegacy(legacy.copy(outbox = emptyList()), setOf("user-a", "user-b")).getValue(Owner.GUEST)
        val after = before.copy(progress = mergeProgress(before.progress, listOf(place("e6", 30 * min, dur = 44 * min, updated = 9))))
        val settled = settleUnclaimed(before, after)
        assertEquals(setOf("film", "e5"), settled.unclaimed!!.progress)
    }

    // ------------------------------------------------------------------ how much is kept

    @Test fun `over the limit, glances go first, then finished titles - places to resume and marks last`() {
        val map = buildMap {
            put("resume", place("resume", 20 * min, updated = 1))                                  // oldest, but under way
            put("mark", place("mark", 0, updated = 2).copy(unwatched = true))
            for (i in 0 until 5) put("done$i", place("done$i", 100 * min, updated = 10L + i))
            for (i in 0 until 5) put("glance$i", place("glance$i", 4_000, updated = 100L + i))     // newest, but glances
        }
        val kept = pruneProgress(map, cap = 5)
        assertEquals(setOf("resume", "mark", "done4", "done3", "done2"), kept.keys)
    }

    // ------------------------------------------------------------------ requests named for an account

    @Test fun `a request names its account by its user_id field`() {
        val form = okhttp3.FormBody.Builder().add("pageNumber", "0").add("user_id", "user-a").add("kind", "1").build()
        val req = okhttp3.Request.Builder().url("https://cinemana.shabakaty.cc/api/android/history/").post(form).build()
        assertEquals("user-a", accountNamed(req))
        val get = okhttp3.Request.Builder().url("https://cinemana.shabakaty.cc/api/android/videoGroups").build()
        assertNull(accountNamed(get))
    }

    // ------------------------------------------------------------------ new-episode alerts over months

    @Test fun `finished shows are checked for new episodes in turn - none waits for ever`() {
        val hour = 3_600_000L
        val now = 1_000 * hour
        val shows = (1..30).map { SeriesWatch("s$it", "Show $it", null, "e", 5, checkedAt = it * hour) }
        val first = dueForCheck(shows, now)
        assertEquals((1..12).map { "s$it" }, first.map { it.seriesId })
        // those checked now wait their turn again; the next round takes the next 12
        val after = shows.map { w -> if (first.any { it.seriesId == w.seriesId }) w.copy(checkedAt = now) else w }
        assertEquals((13..24).map { "s$it" }, dueForCheck(after, now + 7 * hour).map { it.seriesId })
    }

    @Test fun `over the limit, shows with a new episode waiting stay, the ones not checked for longest go`() {
        val map = (1..5).associate { "s$it" to SeriesWatch("s$it", "", null, "e", 1, checkedAt = it.toLong()) } +
            ("new" to SeriesWatch("new", "", null, "e", 1, newEpisodeId = "e2", checkedAt = 0))
        assertEquals(setOf("new", "s5", "s4"), pruneSeriesWatch(map, cap = 3).keys)
    }

    /**
     * The settings file of a TV on 1.63, each part as 1.63 wrote it (Gson, the fields of then; a part damaged): read
     * whole and given to the one account known; nothing dropped but the damaged part (which stays in the old file).
     */
    @Test fun `a 1_63 settings file's parts are read and moved, a damaged part doesn't stop the rest`() {
        val legacy = com.cinematv.app.data.repo.legacyFrom(
            progress = """{"m1":{"videoId":"m1","positionMs":600000,"durationMs":6000000,"updatedAt":5,"title":"Film","season":0,"episode":0,"upNext":false,"session":1,"kept":false},""" +
                """"e2":{"videoId":"e2","positionMs":0,"durationMs":2700000,"updatedAt":6,"title":"Show","seriesId":"s","season":1,"episode":2,"upNext":false,"session":0,"kept":false}}""",
            historyLog = """{"m1":1798142400000,"e1":1798142300000}""",
            seriesWatch = """{"s":{"seriesId":"s","title":"Show","lastEpisodeId":"e9","episodeCount":9,"newSeason":false,"newSeasonNo":0,"newEpisodeNo":0,"checkedAt":7,"reason":"recent"}}""",
            recentHidden = """{"old":3}""",
            searches = """["dune","the bear"]""",
            outbox = """[{"what":"list","videoId":"m1","list":"1","add":true,"user":"user-a","at":9}]""",
        )
        assertEquals(2, legacy.progress.size)
        assertEquals(2, legacy.historyLog.size)
        assertEquals("e9", legacy.seriesWatch.getValue("s").lastEpisodeId)
        assertEquals(listOf("dune", "the bear"), legacy.searches)
        assertEquals("user-a", legacy.outbox.single().user)
        val a = splitLegacy(legacy, setOf("user-a")).getValue(A)
        assertEquals(legacy.progress.keys, a.progress.keys)
        assertTrue("its \"not watched\" mark kept", a.progress.getValue("e2").unwatched)
        assertEquals(legacy.historyLog, a.historyLog)
        assertEquals(legacy.seriesWatch, a.seriesWatch)
        assertEquals(legacy.recentHidden, a.recentHidden)
        assertEquals(legacy.outbox, a.outbox)
        val damaged = com.cinematv.app.data.repo.legacyFrom("{not json", """{"m1":1}""", null, null, null, null)
        assertTrue(damaged.progress.isEmpty())
        assertEquals(mapOf("m1" to 1L), damaged.historyLog)
    }
}
