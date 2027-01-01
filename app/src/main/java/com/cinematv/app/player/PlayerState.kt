package com.cinematv.app.player

import com.cinematv.app.data.model.Subtitle
import com.cinematv.app.data.model.TranscodedFile
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.EpisodeExtras

// What the player shows (PlayerScreen, its controls and panels draw it; the renders give it made-up values): the state
// the view model keeps and the screens only read. Until 1.65 at the top of PlayerViewModel.kt.

object Start {
    const val RESUME = -1L   // resume silently (Continue watching, History)
    const val ASK = -2L      // ask "Resume or start over?" when there is a saved position
}

data class PlayerUi(
    val loading: Boolean = true,
    val error: String? = null,
    val video: Video? = null,
    val title: String = "",
    val subtitleLine: String = "",
    val streams: List<TranscodedFile> = emptyList(),
    val streamIndex: Int = 0,
    val subtitles: List<Subtitle> = emptyList(),
    val subtitleIndex: Int = -1,           // -1 = off
    val next: Video? = null,
    val isPlaying: Boolean = false,        // video is actually moving
    val wantPlay: Boolean = false,         // what the user asked for (drives the Play/Pause icon)
    val buffering: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val bufferedMs: Long = 0,
    val skipRange: LongRange? = null,      // seconds; set while inside an intro range
    val ended: Boolean = false,
    val askResumeAt: Long? = null,         // saved position to offer before starting
    val scrubMs: Long? = null,             // target while the user is still pressing ◀/▶
    val speed: Float = 1f,
    val audioTracks: List<String> = emptyList(),
    val audioIndex: Int = 0,
    val stillWatching: Boolean = false,    // "Are you still watching?"
    val exit: Boolean = false,             // close the player (long pause / not watching)
    val episodes: List<Video> = emptyList(),   // all episodes of the show (Episodes panel)
    val currentId: String = "",
    val autoSkip: Boolean = false,         // this show skips its intros by itself (chosen per show)
    val canAutoSkip: Boolean = false,      // a series (the choice is remembered per show)
    val introSkippedAt: Long = 0L,         // when an intro was just skipped automatically (◀ undoes it)
    val creditsAtMs: Long = 0L,            // where the end credits start (Cinemana's data), 0 = not known
    val hasMarkedScenes: Boolean = false,  // Cinemana marks scenes in this title as unsuitable for families
    val sceneSkippedAt: Long = 0L,         // when such a scene was just skipped ("Skip inappropriate scenes")
    val extras: EpisodeExtras = EpisodeExtras(),   // TVmaze / TMDB names and stills
    val subDelayMs: Long = 0L,             // the subtitles moved later (+) or earlier (−), for this title only
    val sleepAt: Long = 0L,                // sleep timer: when playback stops (clock time; 0 = off)
    val sleepAtEnd: Boolean = false,       // sleep timer: stop when this title ends
    val asleep: Boolean = false,           // the sleep timer ran out, and nothing has played since
    val sleepMinutes: Int = 0,             // the sleep timer chosen: minutes, -1 = the end of this title, 0 = off
    val steppedAt: Long = 0L,              // when the quality changed by itself (the connection slowed, or recovered)
    val steppedTo: String = "",            // ... to which quality (its label)
    val steppedWhy: Stepped = Stepped.SLOW,   // ... and why
)

/** Why the quality changed by itself: the connection slowed or recovered; the TV can't decode it smoothly, or at all; Cinemana didn't send it. */
enum class Stepped { SLOW, RECOVERED, TV_BEHIND, TV_CANT, NOT_SENT }

/** ... in words, before the quality it changed to. */
internal fun Stepped.words(): String = com.cinematv.app.ui.t(when (this) {
    Stepped.SLOW -> "Slow connection: switched to"
    Stepped.RECOVERED -> "Connection recovered: back to"
    Stepped.TV_BEHIND -> "This TV can't keep up: switched to"
    Stepped.TV_CANT -> "This TV can't play it: switched to"
    Stepped.NOT_SENT -> "Cinemana didn't send it: switched to"
})
