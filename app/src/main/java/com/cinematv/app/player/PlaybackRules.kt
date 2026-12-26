package com.cinematv.app.player

import com.cinematv.app.CinemaApp
import com.cinematv.app.data.model.Subtitle
import com.cinematv.app.data.model.TranscodedFile
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.FINISHED_AT
import com.cinematv.app.data.repo.ProgressEntry

// The player's decisions, each a plain function of what's playing (no player here: each is tested on its own; the one
// thing read from the TV is its screen's height, [maxStartHeight]). What 1.66 makes smarter changes here, in one place;
// the player only asks (PlayerViewModel).

/** A file's intros (seconds) and where its end credits start (ms, 0 = not known). */
internal class Scenes(val intros: List<LongRange>, val creditsAtMs: Long)
internal val NO_SCENES = Scenes(emptyList(), 0L)

/**
 * Cinemana's intro list for a file ("introSkipping", what the official app's Skip intro uses), [durMs] long: a range
 * starting in the first half is an intro (or a recap); one starting in the last fifth and running to the end is the end
 * credits. Ranges outside the file, and shorter than 3 seconds, are dropped.
 */
internal fun scenesOf(ranges: List<LongRange>, durMs: Long): Scenes {
    val durS = durMs / 1000
    val all = ranges.filter { it.first >= 0 && it.last <= durS + 2 && it.last - it.first >= 3 }.distinct().sortedBy { it.first }
    val intros = all.filter { it.first < durS / 2 && it.last - it.first <= 600 }
    val credits = all.lastOrNull { it.first >= durS * 0.8 && it.last >= durS * 0.9 }
    return Scenes(intros, credits?.let { it.first * 1000 } ?: 0L)
}

/** How many seconds before an intro's end (as Cinemana gives it) Skip intro lands. */
internal const val SKIP_EARLY_S = 3L

/** The intro whose Skip intro button shows at [secs]: inside it, not in its last [SKIP_EARLY_S] seconds, not passed. */
internal fun skipButtonRange(secs: Long, intros: List<LongRange>, passed: Set<LongRange>): LongRange? =
    intros.firstOrNull { secs >= it.first && secs < it.last - SKIP_EARLY_S && it !in passed }

/**
 * The intro skipped by itself at [secs] (for shows where that's on), only when playback runs into its start (its first
 * 3 seconds): never when a seek, a resume or another skip lands in its middle, never one over 3 minutes long or starting
 * after the first quarter of the [durMs] (the Skip intro button is there for those), each once ([done]: skipped or
 * passed), so seeking back into it works; a message says so, and ◀ undoes it.
 */
internal fun autoSkipRange(secs: Long, durMs: Long, intros: List<LongRange>, done: Set<LongRange>): LongRange? =
    intros.firstOrNull {
        secs >= it.first && secs <= it.first + 3 && secs < it.last - SKIP_EARLY_S && it.last - it.first <= 180 &&
            it.first * 1000 <= durMs / 4 && it !in done
    }

/**
 * How far back a title goes on after a break, as YouTube does: nothing after a short pause, about 5
 * seconds after several minutes, about 10 after an hour or more (the next day…). Used when a saved
 * place is resumed (Continue watching, a title's page, Watch Next); in the player, only after being
 * away (see [PlayerViewModel.onStopped]).
 */
internal fun resumeStepBackMs(breakMs: Long): Long = when {
    breakMs >= 60 * 60_000L -> 10_000L
    breakMs >= 3 * 60_000L -> 5_000L
    else -> 0L
}

/**
 * The file the player starts with: the quality picked for this show in the player's Quality panel, else the
 * highest the TV's screen shows ([maxHeight]: 1080 on a Full HD TV, 2160 on a 4K one: [maxStartHeight]).
 */
internal fun pickStream(streams: List<TranscodedFile>, qualityHeight: Int?, maxHeight: Int = 1080): Int =
    qualityHeight?.takeIf { it > 0 }?.let { h -> streams.indexOfFirst { it.height == h }.takeIf { it >= 0 } }
        ?: streams.indexOfFirst { it.height in 1..maxHeight }.takeIf { it >= 0 } ?: 0

/**
 * The file an episode starts with, and is got ready in: [pickStream]'s, unless the connection has just shown it can't keep
 * that up ([atMost]: the tallest it can, [QualityControl.nextAtMost]); then the best within it. Not when the quality was
 * picked by hand, nor when the usual file is on the TV already ([whole]: by its index).
 */
internal fun startStream(streams: List<TranscodedFile>, qualityHeight: Int?, maxHeight: Int, atMost: Int, whole: (Int) -> Boolean): Int {
    val usual = pickStream(streams, qualityHeight, maxHeight)
    val height = streams.getOrNull(usual)?.height ?: return usual
    if (atMost >= height || pickedByHand(streams, qualityHeight, maxHeight) || whole(usual)) return usual
    val lower = streams.indices.filter { streams[it].height in 1 until height }
    return lower.filter { streams[it].height <= atMost }.maxByOrNull { streams[it].height } ?: lower.minByOrNull { streams[it].height } ?: usual
}

/** A quality was picked for the show, other than the usual start (the usual one picked is as if none were). */
internal fun pickedByHand(streams: List<TranscodedFile>, qualityHeight: Int?, maxHeight: Int): Boolean =
    (qualityHeight ?: 0) > 0 && pickStream(streams, qualityHeight, maxHeight) != pickStream(streams, null, maxHeight)

/**
 * How long after the last press a jump is made: soon when the place is here already (loaded, or on the TV); else longer
 * than a held button takes to repeat (Android: half a second), so holding it doesn't open the file at its first press.
 */
internal fun jumpAfterMs(here: Boolean): Long = if (here) 250L else 550L

/**
 * A title taken up partway starts at the last point before its place that the video can start from, when it's at most this
 * much earlier. To start at the exact second, everything from that point on is loaded and decoded before the first picture
 * (they can be ten seconds apart: in 4K, more to load than what the start itself waits for).
 */
internal const val START_EARLIER_US = 12_000_000L

/** "Picture in" on the details panel: all of it, and how much of it went into opening the file (its index read). */
internal fun pictureInText(pictureMs: Long, openedMs: Long, opening: String): String =
    if (pictureMs < 0 || openedMs !in 0..pictureMs) durationText(pictureMs)
    else durationText(pictureMs) + " (" + opening + " " + durationText(openedMs) + ")"

/** A jump has settled this long after it: the background download goes on from there. */
internal const val JUMP_SETTLED_MS = 1_500L

/** The highest quality a title starts in on a screen [screenHeight] tall: the screen's own, never below 1080p. */
internal fun startHeightFor(screenHeight: Int): Int = maxOf(1080, screenHeight)

/**
 * The highest quality a title starts in on this TV ([startHeightFor] its screen: the tallest of its modes, their
 * shorter side): 4K files only on a 4K TV; 1080p on a Full HD TV, or when the screen can't be read.
 */
internal val maxStartHeight: Int by lazy {
    startHeightFor(runCatching {
        val d = CinemaApp.instance.getSystemService(android.hardware.display.DisplayManager::class.java)
            .getDisplay(android.view.Display.DEFAULT_DISPLAY)
        (d.supportedModes.toList() + d.mode).maxOf { minOf(it.physicalWidth, it.physicalHeight) }
    }.getOrDefault(0))
}

/** Watched this far, the title counts as finished: [FINISHED_AT] of it, or its end credits when they're known. */
internal fun finishedAt(posMs: Long, durMs: Long, creditsAtMs: Long): Boolean =
    durMs > 0 && (posMs.toFloat() / durMs >= FINISHED_AT || (creditsAtMs > 0 && posMs >= creditsAtMs))

/** The scene Cinemana marks as unsuitable for families that [posMs] is in (a quarter second either side), if any. */
internal fun markedSceneAt(posMs: Long, scenes: List<LongRange>): LongRange? =
    scenes.firstOrNull { posMs >= it.first * 1000 - 250 && posMs < it.last * 1000 + 250 }

/** Where playing goes on after a marked [scene]: just past it, never past the end. */
internal fun pastScene(scene: LongRange, durMs: Long): Long = (scene.last * 1000 + 250).coerceAtMost(durMs)

/**
 * How long a title must have played before it goes into the Cinemana history: about 2 minutes (a third of a very short
 * one). Opening an episode by mistake doesn't mark it or move "Up next" forward.
 */
internal fun playedEnoughToLog(durMs: Long): Long = if (durMs > 0) minOf(120_000L, durMs / 3) else 120_000L

/** The place is saved again once it has moved more than this either way since the last save. */
internal const val SAVE_EVERY_MS = 10_000L
internal fun dueToSave(posMs: Long, lastSavedMs: Long): Boolean =
    posMs - lastSavedMs > SAVE_EVERY_MS || lastSavedMs - posMs > SAVE_EVERY_MS

/** "Are you still watching?": after 3 episodes in a row, or 2½ hours, with no button pressed. */
internal fun asksStillWatching(autoPlayedInRow: Int, idleMs: Long): Boolean = autoPlayedInRow >= 3 || idleMs > 150 * 60_000L

/** Paused this long, the player closes so the TV can sleep: 30 minutes, or 5 once "still watching?" went unanswered. */
internal fun closesAfterPauseMs(asked: Boolean): Long = if (asked) 5 * 60_000L else 30 * 60_000L

/** One stop to load longer than this: enough for a lower quality, unless nothing comes in at all ([QualityControl]). */
internal const val STALL_STEP_DOWN_MS = 8_000L

/** Where [video] is as the player saves it ([positionMs] its length when finished). */
internal fun progressAt(
    video: Video, title: String, root: Video?,
    positionMs: Long, durationMs: Long, session: Long, now: Long,
) = ProgressEntry(
    videoId = video.id, positionMs = positionMs, durationMs = durationMs,
    updatedAt = now,
    title = title.ifBlank { video.title() },
    image = root?.thumb ?: video.thumb,
    seriesId = root?.id, season = video.seasonNo, episode = video.episodeNo,
    session = session,
)

/** The next episode, "up next" in Continue watching (just after the finished one). */
internal fun upNextOf(
    next: Video, title: String, root: Video?,
    current: Video?, now: Long,
) = ProgressEntry(
    videoId = next.id, positionMs = 0, durationMs = 0,
    updatedAt = now + 1,
    title = title, image = root?.thumb ?: next.thumb ?: current?.thumb,
    seriesId = root?.id, season = next.seasonNo, episode = next.episodeNo, upNext = true,
)

/**
 * What a finished episode writes, in one step so one can't land without the other: "finished" and its next episode up
 * next; but never an "up next" over a next episode already under way ([nextNow]: what's saved of it).
 */
internal fun finishWrite(
    done: ProgressEntry, next: ProgressEntry?,
    nextNow: ProgressEntry?,
): List<ProgressEntry> = if (next != null && nextNow?.isInProgress != true) listOf(done, next) else listOf(done)

/**
 * The subtitle a title starts with: the one last chosen for its show ([showChoice]: a label, or "off"), else Arabic when
 * subtitles are on ([enabled]), else the first; -1 = none.
 */
internal fun startingSubtitle(subs: List<Subtitle>, enabled: Boolean, showChoice: String?): Int {
    var index = if (!enabled || subs.isEmpty()) -1 else subs.indexOfFirst { it.isArabic }.takeIf { it >= 0 } ?: 0
    when (showChoice) {
        null -> Unit
        "off" -> index = -1
        else -> subs.indexOfFirst { it.label == showChoice }.takeIf { it >= 0 }?.let { index = it }
            ?: subs.indexOfFirst { it.name == showChoice.substringBefore(" · ") }.takeIf { it >= 0 }?.let { index = it }
    }
    return index
}

/** Where a title starts: at a place, or with "Resume or start over?" offering [savedMs]. */
internal sealed interface StartAt {
    data class Begin(val ms: Long) : StartAt
    data class Ask(val savedMs: Long) : StartAt
}

/**
 * Where a title opened at [startMs] (a place, [Start.RESUME] or [Start.ASK]) starts, given its saved place [own]: a place
 * under way goes on a little earlier after a long break (as YouTube does: [resumeStepBackMs]); one rewound near its
 * start and left there simply goes on from there (nothing to ask); else the beginning.
 */
internal fun whereToStart(startMs: Long, own: ProgressEntry?, now: Long): StartAt {
    val saved = own?.takeIf { it.isInProgress }?.let { e -> (e.positionMs - resumeStepBackMs(now - e.updatedAt)).coerceAtLeast(0L) }
    val keptAt = own?.takeIf { !it.isInProgress && it.inContinue }?.positionMs
    return when {
        startMs >= 0 -> StartAt.Begin(startMs)
        startMs == Start.ASK && saved != null -> StartAt.Ask(saved)
        else -> StartAt.Begin(saved ?: keptAt ?: 0L)
    }
}

/**
 * Play after a pause of [pauseMs]: a few seconds back only when you were really away ([away]: the player left the
 * screen, as when the screensaver came on, the TV slept or another app opened), or the pause lasted 30 minutes or more.
 * Otherwise it goes on exactly where it stopped (0).
 */
internal fun stepBackAfterPause(pauseMs: Long, away: Boolean): Long = when {
    away -> maxOf(5_000L, resumeStepBackMs(pauseMs))
    pauseMs >= 30 * 60_000L -> resumeStepBackMs(pauseMs)
    else -> 0L
}

/** A file that ended long before its length (under 90 %) was cut short: not "watched", and nothing plays next by itself. */
internal fun cutShort(posMs: Long, durMs: Long): Boolean = durMs > 0 && posMs < durMs * 0.9
