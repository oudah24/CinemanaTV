package com.cinematv.app.player

import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.Library
import com.cinematv.app.data.repo.ProgressEntry
import com.cinematv.app.data.repo.ProgressOrder
import com.cinematv.app.data.repo.Stores
import com.cinematv.app.data.repo.Subscriptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The title playing, as [WatchRecord] reads it when it writes something down. */
internal class NowPlaying(
    /** The title the player is on (its file may still be loading). */
    val id: String,
    /** Its file is in the player and has started at its place: only then does anything about it count. */
    val counts: Boolean,
    val video: Video?,
    val title: String,
    val root: Video?,
    val next: Video?,
    val episodes: List<Video>,
    val positionMs: Long,
    /** The player's length of the file (≤ 0: not known yet). */
    val durationMs: Long,
)

/**
 * What the player writes down about the title playing, for the account it was opened for ([owner]): its place, "finished"
 * with the next episode up next, the Cinemana history, the show's last episode watched. Each at most once per title, and
 * only once the title's own file plays ([NowPlaying.counts]). Writes go through [scope] (the app's), so the last ones
 * still land when the player closes. Until 1.65 this was seven of the player's fields and six of its functions.
 */
internal class WatchRecord(
    private val stores: Stores,
    private val library: Library,
    private val subscriptions: Subscriptions,
    private val scope: CoroutineScope,
    private val now: () -> NowPlaying,
) {
    /**
     * Whose watching this is: the account signed in when the player opened (or the guest). Its places, its history
     * and its alerts are saved to it, also those saved after it signs out (the player closing, a save that lands late).
     */
    val owner = stores.ownerNow()

    /** Which viewing of the title wrote a place (a finished episode stays finished in that viewing). */
    private var session = 0L
    private var lastSaved = 0L
    private var logged = false
    /** Real playback time of the title (for the history). */
    private var playedMs = 0L
    private var finishedHandled = false
    private var finishSaved = false

    /** Another title starts (at [at], the clock): nothing of it is written down yet. */
    fun newTitle(at: Long) {
        session = at
        finishSaved = false
        logged = false
        playedMs = 0L
        lastSaved = 0L
        finishedHandled = false
    }

    /**
     * [stepMs] more of real playback. Only real watching goes into the Cinemana history: about two minutes of it
     * ([playedEnoughToLog]); opening an episode by mistake doesn't mark it or move "Up next" forward.
     */
    fun played(stepMs: Long, durMs: Long) {
        if (logged) return
        playedMs += stepMs
        if (playedMs >= playedEnoughToLog(durMs)) logToHistory(now())
    }

    /** The place has moved far enough since it was last saved ([dueToSave]). */
    fun saveDue(posMs: Long): Boolean = dueToSave(posMs, lastSaved)

    /** The title is finished (its credits, or its end): written down once, with its next episode up next. */
    fun finished() {
        val p = now()
        saveFinished(p)
        onFinishedOnce(p)
        logToHistory(p)
    }

    /** Saves where the title is; unless [force]d, not in its first 5 seconds. */
    fun save(force: Boolean = false) {
        val entry = entry(now()) ?: return
        if (!force && entry.positionMs < 5_000) return
        lastSaved = entry.positionMs
        scope.launch { stores.saveProgressFor(owner, entry) }
    }

    private fun logToHistory(p: NowPlaying) {
        if (logged) return
        logged = true
        val id = p.id
        val v = p.video?.takeIf { it.id == id }
        val show = p.root?.id
        // (the app's scope: the tries again keep going even if the player is closed)
        scope.launch {
            library.logWatched(id, owner)
            subscriptions.clearNewEpisode(id, owner, show, v?.seasonNo ?: 0, v?.episodeNo ?: 0)
        }
    }

    /** The last episode there is, watched: remembered, to flag a new season or episode later. */
    private fun onFinishedOnce(p: NowPlaying) {
        if (finishedHandled) return
        finishedHandled = true
        val root = p.root ?: return
        val v = p.video ?: return
        if (p.next != null || p.episodes.isEmpty()) return
        val title = p.title
        val count = p.episodes.size
        scope.launch {
            subscriptions.rememberFinishedShow(root.id, title, root.thumb ?: v.thumb, v.id, count, season = v.seasonNo, episode = v.episodeNo, owner = owner)
        }
    }

    /** "Finished" and "next episode" are written together, in one step, so one can't land without the other. */
    private fun saveFinished(p: NowPlaying) {
        if (finishSaved) return
        val done = entry(p, finished = true) ?: return     // (only the current title's file counts)
        finishSaved = true
        val next = p.next?.let { ProgressOrder.stamp(upNextOf(it, p.title, p.root, p.video, System.currentTimeMillis())) }
        scope.launch {
            val nextNow = next?.let { stores.progressOf(owner)[it.videoId] }
            stores.saveProgressFor(owner, *finishWrite(done, next, nextNow).toTypedArray())
        }
    }

    /** Where the title is (or "finished"), as it's saved; null when nothing of it can count yet. */
    private fun entry(p: NowPlaying, finished: Boolean = false): ProgressEntry? {
        if (!p.counts) return null
        val video = p.video ?: return null
        val dur = p.durationMs.takeIf { it > 0 } ?: return null
        // (numbered now, as it's made: a save that lands late never undoes a later one)
        return ProgressOrder.stamp(progressAt(video, p.title, p.root, if (finished) dur else p.positionMs, dur, session, System.currentTimeMillis()))
    }
}
