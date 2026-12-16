package com.cinematv.app.ui.components

import android.graphics.Bitmap
import com.cinematv.app.CinemaApp
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.CardArt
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

    /** What's written on the picture at [url], when it was read already; null = not yet (or the reader is off). */
    fun known(url: String): Writing? = if (on) backdrops.writing(url) else null

    /** The reader's answers for [CardArt.decide] (null: the reader is off, TMDB's marks are trusted). */
    fun answers(): ((String) -> Writing?)? = if (on) ::known else null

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
     * Reads the picture at [url] (once): [soon] when a card on screen waits for it (it goes first).
     * The answer is null when it couldn't be read (no picture, reader off): the card then follows TMDB.
     * [again]: read even though an answer is kept (one from an earlier version).
     */
    fun request(url: String, names: List<String>, soon: Boolean, again: Boolean = false): Deferred<Writing?> {
        if (!again) backdrops.writing(url)?.let { return CompletableDeferred(it) }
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
     * Pictures read by an earlier version of the reader (it didn't look for a title written twice, or for
     * writing it can't read): read again in the background, their earlier answer counting meanwhile.
     */
    fun refresh(urls: List<String>, names: List<String>) {
        if (!on) return
        for (u in urls) if (u.isNotBlank() && backdrops.writingIsOld(u)) request(u, names, soon = false, again = true)
    }

    private suspend fun work() {
        while (true) {
            // a video playing gets the TV's whole attention
            while (PosterWarmer.playerOpen) delay(1_000)
            val job = synchronized(lock) {
                urgent.removeFirstOrNull() ?: later.removeFirstOrNull() ?: run { running = false; null }
            } ?: return
            val answer = if (!on) null else runCatching { readNow(job.url, job.names, job.soon) }.getOrNull()
            synchronized(lock) { waiting.remove(job.url) }
            if (answer != null) backdrops.noteWriting(job.url, answer)
            job.done.complete(answer)
        }
    }

    private suspend fun readNow(url: String, names: List<String>, soon: Boolean): Writing? {
        val picture = picture(url, soon) ?: return null
        val lines = recognize(picture) ?: return null
        return judge(lines, picture.height, names)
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
    internal class Line(val text: String, val height: Int, val block: Int)

    /** The lines of writing found on the picture; null when the reader failed. */
    private fun recognize(picture: Bitmap): List<Line>? = try {
        val text = Tasks.await(recognizer.process(InputImage.fromBitmap(picture, 0)), 20, TimeUnit.SECONDS)
        failures = 0
        text.textBlocks.flatMapIndexed { b, block ->
            block.lines.mapNotNull { line -> line.boundingBox?.let { box -> Line(line.text, box.height(), b) } }
        }
    } catch (e: Throwable) {
        // the reader's parts missing on this TV, or failing again and again: it's switched off
        if (e is LinkageError || ++failures >= 4) broken = true
        null
    }

    /**
     * TWICE: the title is written in two places or more (two blocks of writing, each with most of the
     * title's own words: a tour's logo on one side and the full title in the middle); BIG: a line naming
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
        for (line in lines) {
            val w = words(line.text)
            if (w.isEmpty()) continue
            val share = line.height.toFloat() / height
            val isWhole = w.joinToString(" ") in whole
            val hit = isWhole || w.any { word -> strong.any { same(word, it) } }
            if (hit) {
                tallest = maxOf(tallest, share)
                if (share >= PLACE_LINE) {
                    placeWords.getOrPut(line.block) { HashSet() }.addAll(w)
                    if (isWhole) wholeIn += line.block
                }
            } else if (share >= BIG_LINE && line.text.count { it.isLetter() } >= 2) otherBig = true
        }
        val places = placeWords.count { (block, ws) ->
            block in wholeIn || perName.any { n ->
                val need = minOf(3, kotlin.math.ceil(n.size * 0.6).toInt())
                n.count { word -> ws.any { same(it, word) } } >= need
            }
        }
        return when {
            places >= 2 -> Writing.TWICE
            tallest >= BIG_LINE -> Writing.BIG
            tallest > 0f -> Writing.SMALL
            otherBig -> Writing.OTHER
            else -> Writing.NONE
        }
    }

    private val COMMON = setOf(
        "the", "and", "for", "with", "from", "part", "movie", "film", "season", "series", "episode", "chapter",
        "vol", "volume", "dubbed", "new", "one", "two",
    )

    private fun words(s: String): List<String> =
        s.lowercase().replace(Regex("""['’`]"""), "").split(Regex("""[^\p{L}\p{N}]+""")).filter { it.isNotBlank() }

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
