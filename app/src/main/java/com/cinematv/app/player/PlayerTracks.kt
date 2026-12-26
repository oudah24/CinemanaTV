package com.cinematv.app.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.text.Cue
import androidx.media3.exoplayer.ExoPlayer
import com.cinematv.app.attempt
import com.cinematv.app.data.model.Subtitle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/**
 * The subtitle and audio tracks of the title playing. Every subtitle file is attached to the video at once (switching is
 * then instant: no reload); the chosen one shows through the player's text track, or, moved earlier or later, through
 * the app itself from the file's lines. Until 1.65 this was the player's own fields and functions; 1.66's subtitle and
 * audio reliability work changes it here. The player's state (what's chosen) stays the view model's.
 */
internal class PlayerTracks(private val player: ExoPlayer, private val scope: CoroutineScope) {
    /** The subtitle text on screen now: drawn by the app's own overlay ([SubtitleText]) so it can be fully styled. */
    private val _cues = MutableStateFlow("")
    val cues: StateFlow<String> = _cues

    /** Subtitle index → label of its track in the current video. */
    private var attached: Map<Int, String> = emptyMap()
    /** The chosen subtitle is read from Cinemana by the player (its download failed earlier). */
    var chosenFromCinemana = false
        private set
    /** This title carried on without its chosen subtitle once already (it couldn't be read). */
    var chosenDropped = false
        private set

    // moved timing: the chosen subtitle's own lines, shown by the app while their timing is moved
    private var ownLines: List<TimedText>? = null
    private var ownLinesFor = ""
    private var timingJob: Job? = null

    private var audioGroups: List<Tracks.Group> = emptyList()
    /** The audio track picked by hand, and whether it was in this title; the file it was last put back in. */
    private var picked: AudioPick? = null
    private var pickedHere = false
    private var keptIn: androidx.media3.common.TrackGroup? = null

    /** Another title: its subtitles start afresh (the audio picked goes on, by its language). */
    fun newTitle() {
        pickedHere = false
        chosenDropped = false
        timingJob?.cancel(); ownLines = null; ownLinesFor = ""
    }

    /** Carry on without the chosen subtitle (once per title). */
    fun dropChosen() {
        chosenDropped = true
    }

    /**
     * Every subtitle of [subs] onto the TV, in parallel: [chosen] may take a while; the others never hold up the start
     * for long (a slow one keeps downloading in the background and is ready next time).
     */
    suspend fun download(subs: List<Subtitle>, chosen: Int): List<Pair<Int, Uri?>> = coroutineScope {
        subs.mapIndexed { i, sub ->
            async { i to withTimeoutOrNull(if (i == chosen) 10_000L else 1_500L) { SubtitleFiles.local(sub) } }
        }.map { it.await() }
    }

    /**
     * The video's subtitle tracks from the [local] files: those that downloaded fine, and one that didn't only if it's
     * the [chosen] one (the player then reads it from Cinemana; if that fails, the video carries on without it).
     */
    fun attach(subs: List<Subtitle>, chosen: Int, local: List<Pair<Int, Uri?>>): List<MediaItem.SubtitleConfiguration> {
        val configs = ArrayList<MediaItem.SubtitleConfiguration>()
        val labels = HashMap<Int, String>()
        for ((i, uri) in local) {
            val sub = subs[i]
            if (uri == null || (uri.scheme != "file" && i != chosen)) continue
            val label = "cinemana-sub-$i"
            configs += MediaItem.SubtitleConfiguration.Builder(uri)
                .setId(label)
                .setMimeType(mimeFor(sub.extension))
                .setLanguage(if (sub.isArabic) "ar" else "en")
                .setLabel(label)
                .build()
            labels[i] = label
        }
        attached = labels
        chosenFromCinemana = local.any { (i, uri) -> i == chosen && uri != null && uri.scheme != "file" }
        return configs
    }

    /** The text track as a new file starts: the chosen subtitle on when it's attached, else off. */
    fun startWith(params: TrackSelectionParameters.Builder, chosen: Int): TrackSelectionParameters.Builder =
        params.clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, chosen !in attached)

    /** No subtitle text on screen (a new file). */
    fun clearText() {
        _cues.value = ""
    }

    /** The player's own subtitle lines changed (ignored while the app shows moved lines itself). */
    fun onCues(cues: List<Cue>) {
        if (timingJob?.isActive == true) return
        _cues.value = cueText(cues)
    }

    /** Shows subtitle [index] (or none: -1) using the tracks already attached; false when it isn't attached. */
    fun show(index: Int, tracks: Tracks = player.currentTracks): Boolean {
        val params = player.trackSelectionParameters.buildUpon()
        if (index < 0) {
            player.trackSelectionParameters = params.clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
            _cues.value = ""
            return true
        }
        val label = attached[index] ?: return false
        val text = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT && it.length > 0 }
        if (text.isEmpty()) return tracks.groups.isEmpty()   // tracks not known yet: applied when they arrive
        val f = { g: Tracks.Group -> g.getTrackFormat(0) }
        // by its label/id; else by position (attached files come after any built into the video, in order)
        val group = text.firstOrNull { f(it).label == label || f(it).id?.endsWith(label) == true }
            ?: attached.keys.sorted().indexOf(index).let { pos -> text.takeLast(attached.size).getOrNull(pos) }
            ?: return false
        if (group.isSelected && !player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)) return true
        player.trackSelectionParameters = params
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
            .build()
        _cues.value = ""
        return true
    }

    /** Another subtitle has its own timing: back to the file's. */
    fun stopMoving() {
        timingJob?.cancel()
    }

    /**
     * Shows [sub]'s lines moved by [delayMs] (later +, earlier −), read live; the player can't show a line before its
     * time, so the app shows them itself. At 0 the player shows them again. [cantMove]: this file's timing can't be
     * moved (not a .srt / .vtt).
     */
    fun move(sub: Subtitle?, delayMs: () -> Long, cantMove: () -> Unit) {
        timingJob?.cancel()
        if (delayMs() == 0L) { _cues.value = cueText(player.currentCues.cues); return }
        sub ?: return
        timingJob = scope.launch {
            val lines = ownLines.takeIf { ownLinesFor == sub.url } ?: readLines(sub)?.also { ownLines = it; ownLinesFor = sub.url }
            if (lines == null) {
                cantMove()
                return@launch
            }
            while (isActive) {
                _cues.value = SubtitleLines.at(lines, player.currentPosition - delayMs())
                delay(60)
            }
        }
    }

    /** The audio tracks' names when the file has more than one (the picker shows only then), and the one playing. */
    fun audioIn(tracks: Tracks): Pair<List<String>, Int> {
        audioGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO && it.length > 0 }
        val labels = audioGroups.mapIndexed { i, g ->
            val f = g.getTrackFormat(0)
            f.label ?: f.language?.let { trackLanguageName(it) } ?: "Track ${i + 1}"
        }
        val sel = audioGroups.indexOfFirst { it.isSelected }.coerceAtLeast(0)
        // Another file (a new quality, the next episode) starts with its own first track: the player's choice was tied
        // to the last file's tracks, so a picked audio went back to the default by itself. (Once per file.)
        val keep = picked?.let { audioFor(it, audioGroups.map(::nameOf), pickedHere) }
        if (keep != null && keep != sel && audioGroups[keep].mediaTrackGroup != keptIn) {
            keptIn = audioGroups[keep].mediaTrackGroup
            play(keep)
            return (if (labels.size > 1) labels else emptyList()) to keep
        }
        return (if (labels.size > 1) labels else emptyList()) to sel
    }

    /** Plays audio track [index]; false when there's no such track. */
    fun selectAudio(index: Int): Boolean {
        if (!play(index)) return false
        picked = AudioPick(nameOf(audioGroups[index]), index, audioGroups.size)
        pickedHere = true
        return true
    }

    private fun nameOf(g: Tracks.Group) = g.getTrackFormat(0).let { it.label to it.language }

    private fun play(index: Int): Boolean {
        val g = audioGroups.getOrNull(index) ?: return false
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, 0))
            .build()
        return true
    }

    /** The text of the player's own subtitle lines. */
    private fun cueText(cues: List<Cue>): String =
        cues.mapNotNull { it.text?.toString()?.trim()?.takeIf { t -> t.isNotEmpty() } }.joinToString("\n")

    /** The subtitle file's lines (the copy kept on the TV, downloaded if need be); null = not a .srt / .vtt. */
    private suspend fun readLines(sub: Subtitle): List<TimedText>? = withContext(Dispatchers.IO) {
        attempt {
            val uri = SubtitleFiles.local(sub) ?: return@attempt null
            if (uri.scheme != "file") return@attempt null
            SubtitleLines.parse(File(uri.path!!).readText(Charsets.UTF_8))
        }.getOrNull()
    }

    private fun mimeFor(ext: String) = when (ext.lowercase()) {
        "vtt", "webvtt" -> MimeTypes.TEXT_VTT
        "ass", "ssa" -> MimeTypes.TEXT_SSA
        "ttml", "xml", "dfxp" -> MimeTypes.APPLICATION_TTML
        else -> MimeTypes.APPLICATION_SUBRIP
    }
}

/** An audio track picked by hand: its label and language, and which of how many it was. */
internal data class AudioPick(val name: Pair<String?, String?>, val index: Int, val of: Int)

/**
 * Which of [tracks] (label to language) is [pick] in another file: the same name, at the same place when several have it;
 * else the same label; else the same language, at the same place when several have it; else, in the [sameTitle], the same
 * place among as many, unless the language there is known to be another. Null: none (the file's own default).
 */
internal fun audioFor(pick: AudioPick, tracks: List<Pair<String?, String?>>, sameTitle: Boolean): Int? {
    val label = pick.name.first
    val language = knownLanguage(pick.name.second)
    fun another(i: Int): Boolean = knownLanguage(tracks[i].second).let { it != null && language != null && it != language }
    fun first(fits: (Int) -> Boolean): Int? = if (pick.index in tracks.indices && fits(pick.index)) pick.index else tracks.indices.firstOrNull(fits)
    if (label != null || language != null) first { tracks[it] == pick.name }?.let { return it }
    if (label != null) first { tracks[it].first == label && !another(it) }?.let { return it }
    if (language != null) first { knownLanguage(tracks[it].second) == language }?.let { return it }
    return pick.index.takeIf { sameTitle && tracks.size == pick.of && it in tracks.indices && !another(it) }
}

/** A track's language without its region ("en-US": "en"); null when the file doesn't say ("und" in an MP4). */
private fun knownLanguage(language: String?): String? =
    language?.substringBefore('-')?.lowercase(java.util.Locale.ROOT)?.takeIf { it.isNotBlank() && it != "und" }

/**
 * An audio track's language, by name ("ar" → "Arabic"), else as the file gives it. Read as a language tag: "en-US" is
 * English (the old `Locale(String)` took it whole, and is deprecated: the one warning of Android's own build, 25 Dec).
 */
internal fun trackLanguageName(language: String): String =
    java.util.Locale.forLanguageTag(language).displayLanguage.ifBlank { language }
