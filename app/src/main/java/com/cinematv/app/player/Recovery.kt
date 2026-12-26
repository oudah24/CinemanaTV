package com.cinematv.app.player

import androidx.media3.common.PlaybackException
import com.cinematv.app.emptyAnswer
import com.cinematv.app.reasonLine
import com.cinematv.app.ui.t

// What goes wrong while playing and what the player does about it: a playback error's next step, a dropped connection's
// tries again, a slow connection's stops. Each decision is plain (no player here); PlayerViewModel carries it out. Until
// 1.65 all of this was spread through the player's listener and its tick; 1.66's recovery work changes it here.

/** Errors that mean the connection dropped (worth trying the same file again). */
internal val NETWORK_ERRORS = setOf(
    PlaybackException.ERROR_CODE_TIMEOUT,
    PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
)

/** What went wrong, in plain words (the player's own code under it, for reporting). */
internal fun playbackMessage(e: PlaybackException): String = when (e.errorCode) {
    in NETWORK_ERRORS -> t("Can't reach Cinemana. Check the connection and try again.")
    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
        t("Cinemana couldn't send this video right now. Try again later.")
    in 4000..4999 -> t("This TV can't play this video's format.")
    else -> t("Something went wrong while playing.")
} + "\n" + e.errorCodeName

/** A title that couldn't be loaded (its details or its files), in plain words, with what failed under it. */
internal fun loadMessage(e: Throwable): String = when {
    // Cinemana answered with nothing: it's Cinemana, not the connection
    e is java.io.IOException && emptyAnswer(e) -> t("Cinemana sent an empty answer. Try again in a moment.") + "\n" + reasonLine(e)
    e is java.io.IOException -> t("Can't reach Cinemana. Check the connection and try again.") + "\n" + reasonLine(e)
    e is IllegalStateException -> e.message ?: t("Couldn't load this video")   // the app's own words
    else -> t("Couldn't load this video") + "\n" + reasonLine(e)
}

/** The player's next step after a playback error. */
internal sealed interface Recovery {
    /** Carry on without the chosen subtitle (it couldn't be read), from the same spot. */
    data object WithoutSubtitle : Recovery
    /** The connection dropped: the same file again, from where it stopped, after [afterMs]. Nothing else changes. */
    data class SameFileAgain(val afterMs: Long) : Recovery
    /** The TV's copy of the file doesn't play (damaged, or the file changed on Cinemana): drop it, read it again. */
    data object WithoutTvCopy : Recovery
    /** This file can't be played (missing on the server, or a format this TV can't decode): the next quality. */
    data class NextQuality(val index: Int) : Recovery
    /** Nothing left to try: say what went wrong. */
    data object GiveUp : Recovery
}

/** How often a dropped connection is tried again before the error shows: about a minute in all. */
internal const val NET_TRIES = 8

/** How long before the [n]th try again: 2 seconds more each time, at most 10. */
internal fun netRetryWaitMs(n: Int): Long = minOf(2_000L * n, 10_000L)

/**
 * What to do about a playback error, in this order. A subtitle the player reads from Cinemana fails before anything
 * else would: carry on without it first. A dropped connection: the same file again ([NET_TRIES] times). Then the TV's
 * own copy, then a subtitle the player can't read, then the next quality. [canDropTvCopy] is asked only when it
 * matters (it looks in the cache).
 */
internal fun recoveryFor(
    network: Boolean,
    subtitleFromCinemana: Boolean,
    subtitleDropped: Boolean,
    netTries: Int,
    canDropTvCopy: () -> Boolean,
    subtitleOn: Boolean,
    streamIndex: Int,
    streamCount: Int,
): Recovery = when {
    network && subtitleFromCinemana && !subtitleDropped -> Recovery.WithoutSubtitle
    network && netTries < NET_TRIES -> Recovery.SameFileAgain(netRetryWaitMs(netTries + 1))
    network -> Recovery.GiveUp
    canDropTvCopy() -> Recovery.WithoutTvCopy
    subtitleOn && !subtitleDropped -> Recovery.WithoutSubtitle
    streamIndex + 1 < streamCount -> Recovery.NextQuality(streamIndex + 1)
    else -> Recovery.GiveUp
}

/**
 * How the connection is doing for the title playing: tries again after it dropped, and stops to load while playing (a
 * slow one). Times are the clock's (ms), given by the player.
 */
internal class ConnectionWatch {
    /** Tries again since the connection last dropped. */
    var tries = 0
        private set
    private var lastFailedAt = 0L
    /** Stops to load within the last two minutes. */
    private val recent = ArrayList<Long>()
    /** When the stop under way began; 0 = not stopped. */
    private var stoppedSince = 0L
    /** This title's stops to load (Playback details). */
    var stops = 0
        private set
    private var soughtAt = 0L
    private var waitedMs = 0L

    /** How long this title's stops to load lasted in all, the one under way too (Playback details). */
    fun waited(now: Long): Long = waitedMs + if (stoppedSince > 0) (now - stoppedSince).coerceAtLeast(0L) else 0L

    /** The connection dropped once more (another try is under way). */
    fun failed(now: Long) {
        tries++
        lastFailedAt = now
    }

    /** Playing again: half a minute after the last drop, the tries start over. */
    fun playing(now: Long) {
        if (tries > 0 && now - lastFailedAt > 30_000) tries = 0
    }

    /** A jump (a seek, a skip, a new quality): the stop to load that follows isn't the connection's. */
    fun sought(now: Long) {
        soughtAt = now
    }

    /**
     * The player started or stopped loading. A stop while playing counts ([playing]: under way and meant to play;
     * not within 3 seconds of a jump). True when that makes three within two minutes ([QualityControl] weighs it).
     */
    fun loading(loading: Boolean, playing: Boolean, now: Long): Boolean {
        if (loading && playing && now - soughtAt > 3_000) {
            stoppedSince = now
            recent += now
            stops++
            recent.removeAll { now - it > 120_000 }
            return recent.size >= 3
        }
        if (!loading) { waitedMs = waited(now); stoppedSince = 0L }
        return false
    }

    /** One stop has lasted longer than [STALL_STEP_DOWN_MS] ([QualityControl] weighs it). */
    fun stoppedTooLong(loading: Boolean, now: Long): Boolean =
        stoppedSince > 0 && loading && now - stoppedSince > STALL_STEP_DOWN_MS

    /** Three stops to load within two minutes (up to [now]). */
    fun threeStops(now: Long): Boolean = recent.count { now - it <= 120_000 } >= 3

    /** How long the stop under way has lasted; 0 = not stopped. */
    fun stoppedFor(loading: Boolean, now: Long): Long = if (stoppedSince > 0 && loading) now - stoppedSince else 0L

    /** Another quality ([now]: the clock's time): its stops count afresh (how long they lasted stays, for the details). */
    fun newQuality(now: Long = 0L) {
        if (now > 0) waitedMs = waited(now)
        recent.clear()
        stoppedSince = 0L
    }

    /** Another title: everything afresh but the last jump. */
    fun newTitle() {
        newQuality()
        stops = 0
        waitedMs = 0L
        tries = 0
    }
}
