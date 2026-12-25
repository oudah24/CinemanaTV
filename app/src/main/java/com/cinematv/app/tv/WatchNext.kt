package com.cinematv.app.tv

import com.cinematv.app.attempt

import android.content.BroadcastReceiver
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.media.tv.TvContract
import android.media.tv.TvContract.WatchNextPrograms
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import com.cinematv.app.CinemaApp
import com.cinematv.app.data.repo.ProgressEntry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Continue watching on the TV's own home screen: the "Play Next" row on Android TV ("Continue
 * watching" on Google TV), with the same titles as Home's row. Android 8 and later; Fire TV doesn't
 * let apps add to its home screen, so nothing happens there.
 *
 *  - It's brought up to date when the app is left (never while watching: TVs ask apps not to write
 *    to the home screen all the time), changing only the cards that changed.
 *  - One card per title: a show's card is its episode under way, its next episode, or a new one.
 *  - Choosing a card opens the title's page and plays on from where it was left.
 *  - A card removed there stays away until that title is watched again.
 */
object WatchNext {
    private const val SCHEME = "cinematv"
    private const val MAX_CARDS = 10
    private const val PREFS = "watch_next_removed"
    private val lock = Mutex()

    /** A card picked on the TV's home screen: what to play, and the page to open under it. */
    class Link(val videoId: String, val detailsId: String)

    /** The card picked on the TV's home screen, when that's how the app was opened. */
    fun linkFrom(intent: Intent?): Link? {
        val u = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.data ?: return null
        if (u.scheme != SCHEME || u.host != "play") return null
        val video = u.getQueryParameter("v")?.takeIf(::isId) ?: return null
        return Link(video, u.getQueryParameter("d")?.takeIf(::isId) ?: video)
    }

    private fun isId(s: String) = s.length in 1..40 && s.all { it.isLetterOrDigit() || it == '-' || it == '_' }

    private fun linkUri(videoId: String, detailsId: String): String = Uri.Builder().scheme(SCHEME).authority("play")
        .appendQueryParameter("v", videoId).appendQueryParameter("d", detailsId).build().toString()

    /** Brings the TV's row up to date (in the background). */
    fun sync(app: CinemaApp) {
        if (Build.VERSION.SDK_INT < 26 || !onTvHomeScreen(app)) return
        app.appScope.launch { lock.withLock { attempt { update(app) } } }
    }

    private fun onTvHomeScreen(context: Context): Boolean =
        !Build.MANUFACTURER.equals("Amazon", ignoreCase = true) &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

    // ------------------------------------------------------------------ what the row should show

    private class Card(
        val key: String,            // the title (show or movie): one card each
        val videoId: String,        // what plays
        val episode: Boolean,
        val title: String,
        val season: Int,
        val number: Int,
        val kind: Int,              // WatchNextPrograms.WATCH_NEXT_TYPE_*
        val engagedAt: Long,
        val positionMs: Long,
        val durationMs: Long,
        val picture: String?,
        val wide: Boolean,
    )

    /** Started, as the TV's guidelines count it: 2 minutes (a movie: 3% if that comes sooner), not finished. */
    private fun started(e: ProgressEntry): Boolean {
        if (!e.isInProgress) return false
        val from = if (e.seriesId != null) 120_000L else minOf(120_000L, e.durationMs * 3 / 100)
        return e.positionMs >= from
    }

    @RequiresApi(26)
    private suspend fun wanted(app: CinemaApp, removed: Map<String, Long>): List<Card> {
        val progress = app.stores.progress.first()
        val alerts = app.stores.seriesWatch.first().values.filter { it.newEpisodeId != null && it.title.isNotBlank() }
        val found = ArrayList<Card>()
        // a new episode (or season) of a show watched to the end
        alerts.forEach { w ->
            found += Card(
                w.seriesId, w.newEpisodeId!!, true, w.title, w.newSeasonNo, w.newEpisodeNo,
                WatchNextPrograms.WATCH_NEXT_TYPE_NEW, w.checkedAt.takeIf { it > 0 } ?: System.currentTimeMillis(), 0, 0,
                w.image, false,
            )
        }
        // under way, or the episode after the one just finished
        progress.values.filter { it.title.isNotBlank() && (started(it) || it.upNext) && !it.offRow }.forEach { e ->
            found += Card(
                e.seriesId ?: e.videoId, e.videoId, e.seriesId != null, e.title, e.season, e.episode,
                if (e.upNext) WatchNextPrograms.WATCH_NEXT_TYPE_NEXT else WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE,
                e.updatedAt, e.positionMs, e.durationMs, e.image, false,
            )
        }
        return found
            .sortedByDescending { it.engagedAt }
            .distinctBy { it.key }
            // removed from the TV's row: not again until it's watched again
            .filter { c -> removed[c.key]?.let { c.engagedAt > it } ?: true }
            .take(MAX_CARDS)
            .map { c ->
                // the title's sharp background picture when the app has one, else its poster
                val wide = attempt { app.repo.backdrops.backgrounds.saved(c.key) }.getOrNull()?.firstOrNull()
                if (wide != null) Card(
                    c.key, c.videoId, c.episode, c.title, c.season, c.number, c.kind, c.engagedAt, c.positionMs, c.durationMs,
                    wide.replace("/t/p/original/", "/t/p/w1280/"), true,
                ) else c
            }
    }

    // ------------------------------------------------------------------ the TV's row

    private class Row(val id: Long, val key: String, val engagedAt: Long, val kind: Int, val positionMs: Long, val link: String, val picture: String)

    @RequiresApi(26)
    private val COLUMNS = arrayOf(
        android.provider.BaseColumns._ID,
        WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID,
        WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS,
        WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE,
        WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS,
        WatchNextPrograms.COLUMN_INTENT_URI,
        WatchNextPrograms.COLUMN_POSTER_ART_URI,
        WatchNextPrograms.COLUMN_BROWSABLE,
    )

    @RequiresApi(26)
    private suspend fun update(app: CinemaApp) {
        val cr = app.contentResolver
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // this app's cards on the TV (the TV only ever shows an app its own)
        val rows = ArrayList<Row>()
        cr.query(WatchNextPrograms.CONTENT_URI, COLUMNS, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val row = Row(c.getLong(0), c.getString(1).orEmpty(), c.getLong(2), c.getInt(3), c.getLong(4), c.getString(5).orEmpty(), c.getString(6).orEmpty())
                // removed by the user in the TV's row (if the app didn't hear of it then)
                if (c.getInt(7) == 0) { markRemoved(prefs, row.key); delete(cr, row.id) } else rows += row
            }
        } ?: return     // (no home screen to show it)
        val cards = wanted(app, removedTimes(prefs)).associateBy { it.key }
        val kept = HashMap<String, Row>()
        rows.forEach { r -> if (r.key in cards && r.key !in kept) kept[r.key] = r else delete(cr, r.id) }
        cards.values.forEach { card ->
            val row = kept[card.key]
            val values = valuesOf(card)
            when {
                row == null -> cr.insert(WatchNextPrograms.CONTENT_URI, values)
                // only a card that changed is written again
                row.engagedAt != card.engagedAt || row.kind != card.kind || row.positionMs != card.positionMs ||
                    row.link != linkUri(card.videoId, card.key) || row.picture != card.picture.orEmpty() ->
                    cr.update(TvContract.buildWatchNextProgramUri(row.id), values, null, null)
            }
        }
    }

    @RequiresApi(26)
    private fun valuesOf(c: Card) = ContentValues().apply {
        put(WatchNextPrograms.COLUMN_TYPE, if (c.episode) WatchNextPrograms.TYPE_TV_EPISODE else WatchNextPrograms.TYPE_MOVIE)
        put(WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE, c.kind)
        put(WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS, c.engagedAt)
        put(WatchNextPrograms.COLUMN_TITLE, c.title)
        if (c.episode && c.season > 0) put(WatchNextPrograms.COLUMN_SEASON_DISPLAY_NUMBER, c.season.toString())
        else putNull(WatchNextPrograms.COLUMN_SEASON_DISPLAY_NUMBER)
        if (c.episode && c.number > 0) put(WatchNextPrograms.COLUMN_EPISODE_DISPLAY_NUMBER, c.number.toString())
        else putNull(WatchNextPrograms.COLUMN_EPISODE_DISPLAY_NUMBER)
        if (c.picture != null) {
            put(WatchNextPrograms.COLUMN_POSTER_ART_URI, c.picture)
            put(WatchNextPrograms.COLUMN_POSTER_ART_ASPECT_RATIO, if (c.wide) WatchNextPrograms.ASPECT_RATIO_16_9 else WatchNextPrograms.ASPECT_RATIO_2_3)
        } else putNull(WatchNextPrograms.COLUMN_POSTER_ART_URI)
        put(WatchNextPrograms.COLUMN_INTENT_URI, linkUri(c.videoId, c.key))
        put(WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID, c.key)
        if (c.kind == WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE) {
            put(WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS, c.positionMs.coerceIn(0, Int.MAX_VALUE.toLong()).toInt())
            put(WatchNextPrograms.COLUMN_DURATION_MILLIS, c.durationMs.coerceIn(0, Int.MAX_VALUE.toLong()).toInt())
        } else {
            putNull(WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS)
            putNull(WatchNextPrograms.COLUMN_DURATION_MILLIS)
        }
    }

    @RequiresApi(26)
    private fun delete(cr: ContentResolver, id: Long) {
        runCatching { cr.delete(TvContract.buildWatchNextProgramUri(id), null, null) }
    }

    // ------------------------------------------------------------------ cards the user removed

    /** The user removed a card in the TV's row: it goes, and stays away until that title is watched again. */
    @RequiresApi(26)
    internal fun removedByUser(context: Context, programId: Long) {
        val cr = context.contentResolver
        val uri = TvContract.buildWatchNextProgramUri(programId)
        val key = runCatching {
            cr.query(uri, arrayOf(WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()
        if (!key.isNullOrEmpty()) markRemoved(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE), key)
        delete(cr, programId)
    }

    private fun markRemoved(prefs: SharedPreferences, key: String) {
        if (key.isEmpty()) return
        val yearAgo = System.currentTimeMillis() - 365L * 24 * 3600_000
        val edit = prefs.edit()
        prefs.all.forEach { (k, v) -> if ((v as? Long ?: 0L) < yearAgo) edit.remove(k) }
        edit.putLong(key, System.currentTimeMillis()).apply()
    }

    private fun removedTimes(prefs: SharedPreferences): Map<String, Long> =
        prefs.all.mapNotNull { (k, v) -> (v as? Long)?.let { k to it } }.toMap()
}

/** The TV tells the app a card was removed from its row (see [WatchNext]). */
class WatchNextRemoved : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Build.VERSION.SDK_INT < 26) return
        val id = intent.getLongExtra(TvContract.EXTRA_WATCH_NEXT_PROGRAM_ID, -1L).takeIf { it > 0 } ?: return
        val app = context.applicationContext
        val done = goAsync()
        Thread({
            runCatching { WatchNext.removedByUser(app, id) }
            done.finish()
        }, "watch-next").start()
    }
}
