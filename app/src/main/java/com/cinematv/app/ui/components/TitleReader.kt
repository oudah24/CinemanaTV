package com.cinematv.app.ui.components

import com.cinematv.app.attempt

import android.graphics.Bitmap
import com.cinematv.app.CinemaApp
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.CardArt
import com.cinematv.app.data.repo.Corners
import com.cinematv.app.data.repo.Writing
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

private val APOSTROPHES = Regex("""['’`]""")
private val NON_WORD = Regex("""[^\p{L}\p{N}]+""")

/**
 * The text reader (Settings → Pictures → "Check titles on pictures"): reads what is written on a card's
 * wide picture, on the TV itself (Google's ML Kit, no internet needed), to know whether the title is
 * written on it, and how big. TMDB's own marks ("has the title written on it") are sometimes wrong both
 * ways: a picture marked as plain with the title written big on it got a second name over it, and one
 * marked as titled had a title too small to read. See [CardArt.decide].
 *
 * Each picture is read once (the answer is kept on the TV). One picture at a time, in the background:
 * the cards on screen first, then the ones about to be shown; nothing while a video plays. It reads
 * Latin letters only: Arabic writing can at most be found as writing it can't read ([Writing.OTHER]). If
 * the reader can't work on this TV, it switches itself off and cards follow TMDB's marks, as before.
 */
object TitleReader {
    private val app get() = CinemaApp.instance
    private val backdrops get() = app.repo.backdrops

    /** A line is "the title written big" from this share of the picture's height (letters about 6% tall and up). */
    private const val BIG_LINE = 0.06f

    /** A place naming the title counts towards "written twice" from this share of the height (not fine print). */
    private const val PLACE_LINE = 0.03f

    /** Didn't work on this TV (several failures in a row): off for the rest of the session. */
    @Volatile private var broken = false
    private var failures = 0

    /** On (Settings → Pictures) and working. */
    val on: Boolean get() = PictureSettings.readTitles && !broken

    /**
     * What's written on the picture at [url], when it was read already; null = not yet (or the reader is off).
     * An answer kept by an earlier version of the reader counts as not read: it's read again before a card
     * uses it (earlier versions missed a title written twice, or writing they can't read).
     */
    fun known(url: String): Writing? = if (on && !backdrops.writing.writingIsOld(url)) backdrops.writing.writing(url) else null

    /** The reader's answers for [CardArt.decide] (null: the reader is off, TMDB's marks are trusted). */
    fun answers(): ((String) -> Writing?)? = if (on) ::known else null

    /** Whether writing was found low on the picture at [url] (subtitles), when it was read: for [CardArt.decide]. */
    fun lowWriting(url: String): Boolean =
        (backdrops.writing.cornersOf(url) ?: 0) and (Corners.BOTTOM_LEFT or Corners.BOTTOM_RIGHT) != 0

    /** The names the title may be written under on its pictures. */
    fun namesOf(video: Video, art: CardArt?): List<String> =
        listOfNotNull(video.enTitle, video.title(false), art?.name).filter { it.isNotBlank() }.distinct()

    private class Job(val url: String, val names: List<String>, var soon: Boolean) {
        val done = CompletableDeferred<Writing?>()
    }

    private val lock = Any()
    private val urgent = ArrayDeque<Job>()
    private val later = ArrayDeque<Job>()
    private val waiting = HashMap<String, Job>()
    private var running = false

    /**
     * Reads the picture at [url] (once): [soon] when a card on screen waits for it (it goes first); [again]: even
     * when it was read before (an answer kept without where the writing is: see [corners]).
     * The answer is null when it couldn't be read (no picture, reader off): the card then follows TMDB.
     */
    fun request(url: String, names: List<String>, soon: Boolean, again: Boolean = false): Deferred<Writing?> {
        if (!again) known(url)?.let { return CompletableDeferred(it) }
        if (!on || url.isBlank()) return CompletableDeferred(null as Writing?)
        synchronized(lock) {
            waiting[url]?.let { j ->
                if (soon && !j.soon) { later.remove(j); urgent.addLast(j); j.soon = true }
                return j.done
            }
            val j = Job(url, names, soon)
            waiting[url] = j
            if (soon) urgent.addLast(j) else {
                later.addLast(j)
                // a long page scrolled through quickly never piles up work: the oldest wishes go
                while (later.size > 300) later.removeFirst().let { old -> waiting.remove(old.url); old.done.complete(null) }
            }
            if (!running) { running = true; app.appScope.launch { work() } }
            return j.done
        }
    }

    /** [request], waiting for the answer. */
    suspend fun read(url: String, names: List<String>, soon: Boolean = false): Writing? = request(url, names, soon).await()

    /**
     * Which corners of the picture at [url] have writing in them ([Corners]), for a card's label (DUBBED…): read now
     * if it was read before that was kept (behind the cards waiting for their looks). Null: not known.
     */
    suspend fun corners(url: String, names: List<String>): Int? {
        backdrops.writing.cornersOf(url)?.let { return it }
        if (!on || url.isBlank()) return null
        request(url, names, soon = false, again = true).await()
        return backdrops.writing.cornersOf(url)
    }

    private suspend fun work() {
        while (true) {
            // a video playing gets the TV's whole attention; scrolling and the app in the background wait too
            while (PosterWarmer.playerOpen || Quiet.busy) if (Quiet.hidden) Quiet.untilShown() else delay(if (PosterWarmer.playerOpen) 1_000 else 150)
            val job = synchronized(lock) {
                urgent.removeFirstOrNull() ?: later.removeFirstOrNull() ?: run { running = false; null }
            } ?: return
            val answer = if (!on) null else attempt { readNow(job.url, job.names, job.soon) }.getOrNull()
            synchronized(lock) { waiting.remove(job.url) }
            if (answer != null) backdrops.writing.noteWriting(job.url, answer.first, answer.second)
            job.done.complete(answer?.first)
        }
    }

    /** What's written on the picture, and in which of its corners. */
    private suspend fun readNow(url: String, names: List<String>, soon: Boolean): Pair<Writing, Int>? {
        val picture = picture(url, soon) ?: return null
        val lines = recognize(picture) ?: return null
        return judge(lines, picture.height, names) to corners(lines, picture.width, picture.height)
    }

    /**
     * The share of a picture's width and height a card's label covers in its corner (with room around it): as wide
     * as DUBBED reaches on a card (just over 40 %: 1.41's 36 % missed a title starting at 39 %).
     */
    private const val CORNER_W = 0.46f
    private const val CORNER_H = 0.27f

    /** The corners ([Corners]) with writing in them: any line of two letters or more reaching into one. */
    internal fun corners(lines: List<Line>, width: Int, height: Int): Int {
        if (width <= 0 || height <= 0) return 0
        val w = width * CORNER_W
        val h = height * CORNER_H
        var bits = 0
        for (l in lines) {
            if (l.right <= l.left || l.bottom <= l.top || l.text.count { it.isLetterOrDigit() } < 2) continue
            val left = l.left < w
            val right = l.right > width - w
            val top = l.top < h
            val bottom = l.bottom > height - h
            if (top && left) bits = bits or Corners.TOP_LEFT
            if (top && right) bits = bits or Corners.TOP_RIGHT
            if (bottom && left) bits = bits or Corners.BOTTOM_LEFT
            if (bottom && right) bits = bits or Corners.BOTTOM_RIGHT
        }
        return bits
    }

    /**
     * The picture at the card's size, from the TV's copy when there is one (decoded in plain memory for
     * the reader); a card on screen waiting for it ([soon]) downloads it in the cards' own lane.
     */
    private suspend fun picture(url: String, soon: Boolean): Bitmap? {
        val loader = if (soon) coil.Coil.imageLoader(app) else app.aheadPictures
        val result = loader.execute(
            coil.request.ImageRequest.Builder(app).data(url)
                .allowHardware(false)
                .allowRgb565(false)
                .bitmapConfig(Bitmap.Config.ARGB_8888)
                .size(780, 439)
                .memoryCachePolicy(coil.request.CachePolicy.DISABLED)
                .build()
        )
        return ((result as? coil.request.SuccessResult)?.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
    }

    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    /** A line of writing found on a picture: its text, its height in pixels, and the place ([block]) it's in. */
    /** A line of writing: its block (as the reader groups them) and where it is (all 0: not known). */
    internal class Line(
        val text: String, val height: Int, val block: Int,
        val left: Int = 0, val top: Int = 0, val right: Int = 0, val bottom: Int = 0,
    )

    /** The lines of writing found on the picture; null when the reader failed. */
    private fun recognize(picture: Bitmap): List<Line>? = try {
        val text = Tasks.await(recognizer.process(InputImage.fromBitmap(picture, 0)), 20, TimeUnit.SECONDS)
        failures = 0
        text.textBlocks.flatMapIndexed { b, block ->
            block.lines.mapNotNull { line -> line.boundingBox?.let { box -> Line(line.text, box.height(), b, box.left, box.top, box.right, box.bottom) } }
        }
    } catch (e: Throwable) {
        // the reader's parts missing on this TV, or failing again and again: it's switched off
        if (e is LinkageError || ++failures >= 4) broken = true
        null
    }

    /**
     * TWICE: the title is written in two places or more (two blocks of writing, each with most of the
     * title's own words, the same ones: a tour's logo on one side and the full title in the middle); BIG: a line naming
     * the title is at least [BIG_LINE] of the picture's height; SMALL: the title is there, smaller; OTHER:
     * no line names it, but there is big writing (letters the reader can't read, such as Arabic, come out
     * as nonsense); NONE: no line names it (small writing, such as a channel's logo, doesn't count).
     * A line names the title when it has one of the title's own words (short common words aside; a
     * long word may be misread by one letter), or is the whole title.
     */
    internal fun judge(lines: List<Line>, height: Int, names: List<String>): Writing {
        if (height <= 0) return Writing.NONE
        val all = names.flatMap { words(it) }.toSet()
        val strong = all.filter { it.length >= 3 && it !in COMMON }.toSet().ifEmpty { all.filter { it.length >= 2 }.toSet() }
        val whole = names.map { words(it).joinToString(" ") }.filter { it.isNotEmpty() }.toSet()
        // each name's own words, for "the title is written here" (most of them in one place)
        val perName = names.map { n -> words(n).filter { it.length >= 3 && it !in COMMON }.toSet() }.filter { it.isNotEmpty() }
        var tallest = 0f
        var otherBig = false
        val placeWords = HashMap<Int, MutableSet<String>>()
        val wholeIn = HashSet<Int>()
        val place = placesOf(lines)
        for ((index, line) in lines.withIndex()) {
            val w = words(line.text)
            if (w.isEmpty()) continue
            val share = line.height.toFloat() / height
            val isWhole = w.joinToString(" ") in whole
            val hit = isWhole || w.any { word -> strong.any { same(word, it) } }
            if (hit) {
                tallest = maxOf(tallest, share)
                if (share >= PLACE_LINE) {
                    placeWords.getOrPut(place[index]) { HashSet() }.addAll(w)
                    if (isWhole) wholeIn += place[index]
                }
            } else if (share >= BIG_LINE && line.text.count { it.isLetter() } >= 2) otherBig = true
        }
        // A place names the title with most of a name's own words (two of a long name's: a stylised logo may be
        // misread, "WORLD" as "VVORLD"); written twice = two places naming it with the same words (a logo in
        // two parts, "MOBILE SUIT" and "GUNDAM THE ORIGIN", is one title).
        val twice = if (perName.isEmpty()) wholeIn.size >= 2 else perName.any { n ->
            val need = if (n.size >= 4) 2 else minOf(3, kotlin.math.ceil(n.size * 0.6).toInt())
            val named = placeWords.mapNotNull { (block, ws) ->
                (if (block in wholeIn) n else n.filter { word -> ws.any { same(it, word) } }.toSet()).takeIf { it.size >= need }
            }
            named.indices.any { i -> (i + 1 until named.size).any { j -> named[i].intersect(named[j]).size >= minOf(2, need) } }
        }
        return when {
            twice -> Writing.TWICE
            tallest >= BIG_LINE -> Writing.BIG
            tallest > 0f -> Writing.SMALL
            otherBig -> Writing.OTHER
            else -> Writing.NONE
        }
    }

    /**
     * Which place each line is in: lines the reader put in one block, and lines stacked close together (one
     * above the other, overlapping sideways: a logo written over several lines, "THE / 1989 / WORLD / TOUR", or
     * in two parts, "MOBILE SUIT" over "GUNDAM THE ORIGIN"), are one place. Lines with no position: by block.
     */
    private fun placesOf(lines: List<Line>): IntArray {
        val root = IntArray(lines.size) { it }
        fun find(i: Int): Int { var x = i; while (root[x] != x) { root[x] = root[root[x]]; x = root[x] }; return x }
        fun join(a: Int, b: Int) { val ra = find(a); val rb = find(b); if (ra != rb) root[rb] = ra }
        fun placed(l: Line) = l.right > l.left && l.bottom > l.top
        for (i in lines.indices) for (j in i + 1 until lines.size) {
            val a = lines[i]; val b = lines[j]
            if (a.block == b.block) { join(i, j); continue }
            if (!placed(a) || !placed(b)) continue
            val h = maxOf(a.height, b.height)
            val sideways = minOf(a.right, b.right) - maxOf(a.left, b.left)       // > 0: they overlap sideways
            val gap = maxOf(a.top, b.top) - minOf(a.bottom, b.bottom)            // < 0: they overlap up and down
            if (sideways > 0 && gap <= h) join(i, j)
        }
        return IntArray(lines.size) { find(it) }
    }

    private val COMMON = setOf(
        "the", "and", "for", "with", "from", "part", "movie", "film", "season", "series", "episode", "chapter",
        "vol", "volume", "dubbed", "new", "one", "two",
    )

    private fun words(s: String): List<String> =
        s.lowercase().replace(APOSTROPHES, "").split(NON_WORD).filter { it.isNotBlank() }

    /** The same word, or (a long one) misread by one letter. */
    private fun same(a: String, b: String): Boolean {
        if (a == b) return true
        if (a.length < 5 || b.length < 5 || kotlin.math.abs(a.length - b.length) > 1) return false
        // one letter changed, added or left out
        var i = 0; var j = 0; var edits = 0
        while (i < a.length && j < b.length) {
            if (a[i] == b[j]) { i++; j++; continue }
            if (++edits > 1) return false
            when {
                a.length > b.length -> i++
                a.length < b.length -> j++
                else -> { i++; j++ }
            }
        }
        return edits + (a.length - i) + (b.length - j) <= 1
    }
}
