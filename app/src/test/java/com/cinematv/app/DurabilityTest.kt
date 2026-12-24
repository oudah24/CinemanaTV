package com.cinematv.app

import com.cinematv.app.data.repo.AccountData
import com.cinematv.app.data.repo.AccountStore
import com.cinematv.app.data.repo.FileSteps
import com.cinematv.app.data.repo.LegacyData
import com.cinematv.app.data.repo.Owner
import com.cinematv.app.data.repo.PendingChange
import com.cinematv.app.data.repo.ProgressEntry
import com.cinematv.app.data.repo.Unclaimed
import com.cinematv.app.data.repo.poolOwner
import com.cinematv.app.data.repo.pruned
import com.cinematv.app.data.repo.splitLegacyTo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The accounts' own files when things go wrong (1.64's last review): writes failing (a full disk, a fault that
 * passes), the TV switched off at each step of a write, damaged and unreadable files, a file that isn't its owner's,
 * a move between two files cut short, the app started again in the middle of the move from 1.63, many changes at
 * once while the account on show changes. Faults are put into the file system's steps ([FileSteps]); "the app
 * starts again" is a new store on the same folder.
 */
class DurabilityTest {
    private val min = 60_000L
    private val A = Owner.of("user-a")
    private val B = Owner.of("user-b")
    private val scopes = ArrayList<CoroutineScope>()

    @After fun stop() = scopes.forEach { it.cancel() }

    /** The file system's steps, with faults put in on demand. */
    private class Faulty : FileSteps() {
        @Volatile var failWrites: (File) -> Boolean = { false }
        @Volatile var failMoves: (File, File) -> Boolean = { _, _ -> false }
        @Volatile var failReads: (File) -> Boolean = { false }
        @Volatile var gate: CountDownLatch? = null                   // a write held here until let go
        val entered = CountDownLatch(1)
        val writes = AtomicInteger()

        override fun write(file: File, bytes: ByteArray) {
            writes.incrementAndGet()
            gate?.let { entered.countDown(); it.await(5, TimeUnit.SECONDS) }
            if (failWrites(file)) {
                file.writeBytes(bytes.copyOf(bytes.size / 2))       // as far as it got
                throw IOException("write failed: ENOSPC (No space left on device)")
            }
            super.write(file, bytes)
        }

        override fun move(from: File, to: File): Boolean {
            if (failMoves(from, to)) throw IOException("switched off")
            return super.move(from, to)
        }

        override fun read(file: File): String? {
            if (failReads(file)) throw IOException("read failed: EIO")
            return super.read(file)
        }
    }

    private fun tempDir(): File = File.createTempFile("durable", "").let { it.delete(); it.mkdirs(); it.deleteOnExit(); it }

    private fun store(dir: File, steps: FileSteps = FileSteps.Real, retry: List<Long> = listOf(60L, 120L, 180L)): AccountStore {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default).also { scopes += it }
        return AccountStore(dir, steps, retry, scope)
    }

    /** The app started again: what its file has (nothing kept in memory). */
    private fun restarted(dir: File): AccountStore = AccountStore(dir)

    private fun of(owner: String) = { f: File -> f.name.startsWith(AccountStore.fileName(owner)) }

    private fun place(id: String, pos: Long) = ProgressEntry(videoId = id, positionMs = pos, durationMs = 100 * min, updatedAt = 1, title = id)

    private fun AccountStore.placeOf(owner: String, id: String) = runBlocking { read(owner).progress[id]?.positionMs }

    private fun waitFor(ms: Long = 3_000, ok: () -> Boolean): Boolean {
        val until = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < until) { if (ok()) return true; Thread.sleep(10) }
        return ok()
    }

    // ------------------------------------------------------------------ writes failing

    /**
     * A full disk: the change stays shown, its owner unsaved, the file as it was (never half). Until 1.64's last
     * review it was tried again only with the owner's next change: with none (the app left there), it was lost.
     * Now it's tried again by itself, and written as soon as there's room.
     */
    @Test fun `storage full - the change stays shown, the file stays whole, and it's written by itself once there's room`() = runBlocking {
        val dir = tempDir()
        val steps = Faulty()
        val s = store(dir, steps)
        s.edit(A) { it.copy(progress = mapOf("film" to place("film", 10 * min))) }
        steps.failWrites = of(A)
        s.edit(A) { it.copy(progress = mapOf("film" to place("film", 50 * min))) }
        assertEquals("shown", 50 * min, s.placeOf(A, "film"))
        assertTrue("known not to be in its file", A in s.unsaved.value)
        assertEquals("the file as it was, whole", 10 * min, restarted(dir).placeOf(A, "film"))
        steps.failWrites = { false }                                   // room again; no other change comes
        assertTrue("written by itself", waitFor { A !in s.unsaved.value })
        assertEquals(50 * min, restarted(dir).placeOf(A, "film"))
    }

    /**
     * A failure that doesn't pass: tried again a few times by itself (bounded), then the screen is told once; every
     * later change and the app going to the background try again; written once the fault is gone.
     */
    @Test fun `a lasting failure is tried a bounded number of times, said once, and written when it passes`() = runBlocking {
        val dir = tempDir()
        val steps = Faulty().apply { failWrites = of(A) }
        val s = store(dir, steps)
        val said = AtomicInteger()
        val listen = launch(Dispatchers.Default) { s.trouble.collect { said.incrementAndGet() } }
        Thread.sleep(50)
        s.edit(A) { it.copy(searches = listOf("dune")) }
        assertTrue("said once the tries are over", waitFor { said.get() == 1 })
        val tries = steps.writes.get()
        assertEquals("the write and 3 tries again", 4, tries)
        Thread.sleep(500)
        assertEquals("no more tries by itself", tries, steps.writes.get())
        s.edit(A) { it.copy(searches = listOf("dune", "heat")) }       // a later change tries again
        assertFalse(s.flush())                                           // and the app going to the background
        assertEquals(tries + 2, steps.writes.get())
        Thread.sleep(400)
        assertEquals("still nothing by itself, and said only once", 1, said.get())
        steps.failWrites = { false }
        assertTrue(s.flush())
        assertEquals(listOf("dune", "heat"), restarted(dir).let { runBlocking { it.read(A).searches } })
        listen.cancel()
    }

    @Test fun `many changes while writes fail - each try writes the newest, nothing is lost once it passes`() = runBlocking {
        val dir = tempDir()
        val steps = Faulty().apply { failWrites = of(A) }
        val s = store(dir, steps)
        repeat(50) { i -> s.edit(A) { it.copy(historyLog = it.historyLog + ("v$i" to i.toLong())) } }
        assertEquals(50, s.read(A).historyLog.size)
        steps.failWrites = { false }
        assertTrue(waitFor { A !in s.unsaved.value })
        assertEquals(50, restarted(dir).let { runBlocking { it.read(A).historyLog.size } })
    }

    /** A change made while its file is being written isn't in that write: its owner stays unsaved until it is. */
    @Test fun `a change made during a write is written after it - never taken as saved`() = runBlocking {
        val dir = tempDir()
        val steps = Faulty().apply { gate = CountDownLatch(1) }
        val s = store(dir, steps)
        val first = launch(Dispatchers.Default) { s.edit(A) { it.copy(searches = listOf("one")) } }
        assertTrue(steps.entered.await(3, TimeUnit.SECONDS))           // the first write is under way
        val second = launch(Dispatchers.Default) { s.edit(A) { it.copy(searches = listOf("two", "one")) } }
        Thread.sleep(100)
        steps.gate!!.countDown()
        joinAll(first, second)
        assertTrue(waitFor { A !in s.unsaved.value })
        assertEquals(listOf("two", "one"), restarted(dir).let { runBlocking { it.read(A).searches } })
    }

    // ------------------------------------------------------------------ switched off, damaged, not theirs

    /** Switched off at each step of a write: the old copy or the new one, never half, never nothing; writing goes on. */
    @Test fun `switched off at any step of a write - the old or the new copy, never half, never none`() {
        val cuts = listOf<Pair<String, (Faulty) -> Unit>>(
            "writing the new copy" to { f -> f.failWrites = { it.name.endsWith(".tmp") } },
            "moving the old one aside" to { f -> f.failMoves = { from, to -> !from.name.endsWith(".tmp") && to.name.endsWith(".bak") } },
            "moving the new one in" to { f -> f.failMoves = { from, _ -> from.name.endsWith(".tmp") } },
        )
        for ((step, cut) in cuts) runBlocking {
            val dir = tempDir()
            val steps = Faulty()
            val s = store(dir, steps, retry = listOf(60_000L))
            s.edit(A) { it.copy(progress = mapOf("film" to place("film", 10 * min))) }
            cut(steps)
            s.edit(A) { it.copy(progress = mapOf("film" to place("film", 50 * min))) }
            val after = restarted(dir)
            val at = after.placeOf(A, "film")
            assertTrue("cut $step: $at", at == 10 * min || at == 50 * min)
            after.edit(A) { it.copy(progress = mapOf("film" to place("film", 70 * min))) }
            assertEquals("cut $step: writing goes on", 70 * min, restarted(dir).placeOf(A, "film"))
        }
    }

    /** A damaged file, or one that can't be read: put aside (never written over, never deleted); the copy before read. */
    @Test fun `a damaged or unreadable file is put aside and never written over - the copy before is read`() = runBlocking {
        for (unreadable in listOf(false, true)) {
            val dir = tempDir()
            val steps = Faulty()
            val s = store(dir, steps)
            s.edit(A) { it.copy(progress = mapOf("film" to place("film", 10 * min))) }
            s.edit(A) { it.copy(progress = mapOf("film" to place("film", 20 * min))) }     // the copy before: 10
            val file = File(dir, AccountStore.fileName(A))
            if (unreadable) steps.failReads = { it == file } else file.writeText("{\"v\":1,\"owner\":\"u:user-a\",\"data\":{\"pro")
            val kept = file.readBytes()
            val again = AccountStore(dir, steps)
            assertEquals("the copy before", 10 * min, again.placeOf(A, "film"))
            steps.failReads = { false }
            again.edit(A) { it.copy(progress = mapOf("film" to place("film", 30 * min))) }
            again.edit(A) { it.copy(progress = mapOf("film" to place("film", 40 * min))) }
            val aside = dir.listFiles()!!.single { it.name.contains(".bad-") }
            assertTrue("kept as it was (unreadable: $unreadable)", aside.readBytes().contentEquals(kept))
            assertEquals(40 * min, restarted(dir).placeOf(A, "film"))
        }
    }

    /** A file under an account's name that is another's (copied, renamed) is never taken as theirs. */
    @Test fun `a file that isn't its owner's is never read as theirs`() = runBlocking {
        val dir = tempDir()
        val s = store(dir)
        s.edit(A) { it.copy(progress = mapOf("film" to place("film", 10 * min)), searches = listOf("a's")) }
        File(dir, AccountStore.fileName(A)).copyTo(File(dir, AccountStore.fileName(B)))
        val again = restarted(dir)
        assertEquals("B gets nothing of A's", AccountData(), again.read(B))
        assertEquals(listOf("a's"), again.read(A).searches)
    }

    // ------------------------------------------------------------------ moves between two files

    private fun guestWithEarlier() = AccountData(
        progress = mapOf("old" to place("old", 30 * min)), historyLog = mapOf("old" to 5L),
        unclaimed = Unclaimed(progress = setOf("old"), historyLog = setOf("old")),
    )

    /**
     * "Earlier viewing on this TV" taken by A, A's file failing. Until 1.64's last review the guest's file was written
     * all the same: after a restart the place was in neither file. Now nothing is lost, it's offered to no one else,
     * and the move finishes by itself once A's file can be written.
     */
    @Test fun `a move cut by the account's file failing loses nothing, offers it to no one else, and finishes later`() = runBlocking {
        val dir = tempDir()
        val steps = Faulty()
        val s = store(dir, steps, retry = listOf(60_000L))
        s.replace(Owner.GUEST, guestWithEarlier())
        steps.failWrites = of(A)
        assertFalse(s.moveUnclaimed(A))
        val after = AccountStore(dir, steps)                            // the app started again, A's file still failing
        assertEquals("still in the guest's file", 30 * min, after.placeOf(Owner.GUEST, "old"))
        assertEquals("on its way to A", A, after.read(Owner.GUEST).unclaimed?.movingTo)
        assertFalse("not given to B", after.moveUnclaimed(B))
        assertNull(after.read(B).progress["old"])
        steps.failWrites = { false }
        assertTrue(after.finishMoves())
        val done = restarted(dir)
        assertEquals(30 * min, done.placeOf(A, "old"))
        assertNull("let go by the guest", done.placeOf(Owner.GUEST, "old"))
        assertNull(done.read(Owner.GUEST).unclaimed)
    }

    /**
     * The same move cut after A's file has it (the TV switched off before the guest's let it go). Until 1.64's last
     * review the guest went on offering it: another account could take the same viewing. Now the next start finishes
     * the move, and nothing is doubled.
     */
    @Test fun `a move cut after the account's file has it is finished at the next start - never given twice`() = runBlocking {
        val dir = tempDir()
        val steps = Faulty()
        val s = store(dir, steps, retry = listOf(60_000L))
        s.replace(Owner.GUEST, guestWithEarlier())
        s.edit(Owner.GUEST) { g -> g.copy(unclaimed = g.unclaimed!!.copy(movingTo = A)) }   // step 1 written
        steps.failWrites = of(Owner.GUEST)                              // switched off before the guest's last write
        assertFalse(s.moveUnclaimed(A))
        val cut = restarted(dir)
        assertEquals("A has it", 30 * min, cut.placeOf(A, "old"))
        assertFalse("the guest's offers it to no one", cut.moveUnclaimed(B))
        assertTrue(cut.finishMoves())                                    // what the next start does
        val done = restarted(dir)
        assertEquals(30 * min, done.placeOf(A, "old"))
        assertEquals("once", 1, done.read(A).historyLog.size)
        assertNull(done.placeOf(Owner.GUEST, "old"))
        assertNull(done.read(B).progress["old"])
    }

    @Test fun `a move whose first step fails moves nothing, and finishes by itself once the guest's file can be written`() = runBlocking {
        val dir = tempDir()
        val steps = Faulty()
        val s = store(dir, steps)
        s.replace(Owner.GUEST, guestWithEarlier())
        steps.failWrites = of(Owner.GUEST)
        assertFalse(s.moveUnclaimed(A))
        assertNull("nothing moved", restarted(dir).placeOf(A, "old"))
        steps.failWrites = { false }
        assertTrue("finished by itself", waitFor { runBlocking { restarted(dir).placeOf(A, "old") } == 30 * min })
        assertTrue(waitFor { runBlocking { restarted(dir).read(Owner.GUEST).unclaimed } == null })
    }

    // ------------------------------------------------------------------ the move from 1.63, started again

    private val legacy = LegacyData(
        progress = mapOf("film" to place("film", 40 * min)), historyLog = mapOf("film" to 9L),
        outbox = listOf(PendingChange(PendingChange.LIST, "x", "1", true, "user-b", 2)),
    )

    /**
     * The move from 1.63's settings file cut short (B's file failing), the app started again: done again, never
     * doubled, the pool to the owner decided the first time, whatever the TV knows by then; what moved on since
     * (the guest's pool, taken by A) isn't brought back.
     */
    @Test fun `the move from 1_63 started again goes to the owner decided first, doubles nothing, brings nothing back`() = runBlocking {
        val dir = tempDir()
        val steps = Faulty()
        val first = store(dir, steps, retry = listOf(60_000L))
        val decided = poolOwner(null) { setOf("user-a", "user-b") }       // two accounts known: the guest's, unclaimed
        assertEquals(Owner.GUEST, decided)
        steps.failWrites = of(B)
        assertFalse("not done: marked done only when every file has its part", first.takeIn(splitLegacyTo(legacy, decided)))
        // meanwhile the guest's pool is taken by A ("Earlier viewing on this TV")
        steps.failWrites = { false }
        assertTrue(AccountStore(dir, steps).moveUnclaimed(A))
        // started again: the TV's cache was emptied, only A is known now; the decision stands
        val again = restarted(dir)
        val owner = poolOwner(decided) { setOf("user-a") }
        assertEquals(Owner.GUEST, owner)
        assertTrue(again.takeIn(splitLegacyTo(legacy, owner)))
        val end = restarted(dir)
        assertEquals("A's, once", 40 * min, end.placeOf(A, "film"))
        assertNull("not offered again", end.read(Owner.GUEST).unclaimed)
        assertNull(end.placeOf(Owner.GUEST, "film"))
        assertEquals("B's waiting change, once", 1, end.read(B).outbox.size)
        assertTrue(again.takeIn(splitLegacyTo(legacy, owner)))            // and again: nothing changes
        assertEquals(1, restarted(dir).read(B).outbox.size)
    }

    // ------------------------------------------------------------------ many at once

    /** Many changes at once from several threads to two accounts while the one on show switches: none lost, none crossed. */
    @Test fun `many changes at once while the account on show switches - none lost, none in the other's file`() = runBlocking {
        val dir = tempDir()
        val s = store(dir)
        val jobs = (0 until 4).map { w ->
            launch(Dispatchers.Default) {
                repeat(100) { i ->
                    val owner = if (i % 2 == 0) A else B
                    s.edit(owner) { it.copy(historyLog = it.historyLog + ("$owner-$w-$i" to i.toLong())) }
                }
            }
        } + launch(Dispatchers.Default) { repeat(200) { i -> s.show(if (i % 2 == 0) A else B) } }
        jobs.joinAll()
        assertTrue(s.flush())
        val end = restarted(dir)
        for (owner in listOf(A, B)) {
            val log = end.read(owner).historyLog
            assertEquals(200, log.size)
            assertTrue("only $owner's", log.keys.all { it.startsWith("$owner-") })
        }
    }

    // ------------------------------------------------------------------ limits

    /** A whole show of 1,000 episodes marked watched: every one kept to send (until 1.64's last review, the last 400). */
    @Test fun `a thousand episodes marked watched keep every change waiting for Cinemana`() {
        val changes = (1..1_000).map { PendingChange(PendingChange.WATCHED, "e$it", user = "user-a", at = it.toLong()) }
        assertEquals(1_000, AccountData(outbox = changes).pruned().outbox.size)
    }
}
