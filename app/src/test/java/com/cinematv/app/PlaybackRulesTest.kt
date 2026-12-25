package com.cinematv.app

import com.cinematv.app.data.model.Subtitle
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.FINISHED_AT
import com.cinematv.app.data.repo.ProgressEntry
import com.cinematv.app.player.Start
import com.cinematv.app.player.StartAt
import com.cinematv.app.player.asksStillWatching
import com.cinematv.app.player.closesAfterPauseMs
import com.cinematv.app.player.cutShort
import com.cinematv.app.player.dueToSave
import com.cinematv.app.player.finishWrite
import com.cinematv.app.player.finishedAt
import com.cinematv.app.player.markedSceneAt
import com.cinematv.app.player.pastScene
import com.cinematv.app.player.playedEnoughToLog
import com.cinematv.app.player.progressAt
import com.cinematv.app.player.scenesOf
import com.cinematv.app.player.startingSubtitle
import com.cinematv.app.player.stepBackAfterPause
import com.cinematv.app.player.upNextOf
import com.cinematv.app.player.whereToStart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The player's decisions as they were inside its tick until 1.65 (each now a function of its own in PlaybackRules):
 * these pin today's behaviour, so 1.66 changes them knowingly.
 */
class PlaybackRulesTest {
    @Test fun `a title is finished at 93 percent, or at its end credits when they are known`() {
        assertFalse(finishedAt(0, 0, 0))                     // no length yet: never
        assertFalse(finishedAt(929, 1_000, 0))
        assertTrue(finishedAt(930, 1_000, 0))
        assertTrue(finishedAt(500, 1_000, 500))              // the credits start here
        assertFalse(finishedAt(499, 1_000, 500))
        assertFalse(finishedAt(900, 1_000, 0))               // credits not known: only the share counts
    }

    @Test fun `the player and the saved places call the same point finished`() {
        for (pos in listOf(928L, 929L, 930L, 931L)) {
            val saved = ProgressEntry(videoId = "e", positionMs = pos * 100, durationMs = 100_000)
            assertEquals("at $pos‰", finishedAt(pos * 100, 100_000, 0), saved.isFinished)
        }
        assertEquals(0.93f, FINISHED_AT)
    }

    @Test fun `a marked scene is found a quarter second either side, and playing goes on just past it`() {
        val scenes = listOf(100L..130L, 600L..610L)
        assertNull(markedSceneAt(99_749, scenes))
        assertEquals(100L..130L, markedSceneAt(99_750, scenes))
        assertEquals(100L..130L, markedSceneAt(130_249, scenes))
        assertNull(markedSceneAt(130_250, scenes))
        assertEquals(600L..610L, markedSceneAt(605_000, scenes))
        assertNull(markedSceneAt(605_000, emptyList()))
        assertEquals(130_250, pastScene(100L..130L, 3_600_000))
        assertEquals(130_000, pastScene(100L..130L, 130_000))   // never past the end
    }

    @Test fun `a title goes into the history after about two minutes, a third of a very short one`() {
        assertEquals(120_000, playedEnoughToLog(0))
        assertEquals(120_000, playedEnoughToLog(3 * 3_600_000L))
        assertEquals(60_000, playedEnoughToLog(180_000))
        assertEquals(120_000, playedEnoughToLog(360_000))
    }

    @Test fun `the place is saved again once it moved more than ten seconds either way`() {
        assertFalse(dueToSave(50_000, 40_000))
        assertTrue(dueToSave(50_001, 40_000))
        assertFalse(dueToSave(30_000, 40_000))
        assertTrue(dueToSave(29_999, 40_000))                 // went back
    }

    @Test fun `still watching is asked after three episodes in a row or two and a half idle hours`() {
        assertTrue(asksStillWatching(3, 0))
        assertFalse(asksStillWatching(2, 150 * 60_000L))
        assertTrue(asksStillWatching(2, 150 * 60_000L + 1))
        assertFalse(asksStillWatching(0, 0))
    }

    @Test fun `paused, the player closes after half an hour, five minutes once still watching went unanswered`() {
        assertEquals(30 * 60_000L, closesAfterPauseMs(asked = false))
        assertEquals(5 * 60_000L, closesAfterPauseMs(asked = true))
    }

    private val show = Video(nb = "s1", enTitle = "The Show", imgMediumThumbObjUrl = "show.jpg")
    private val episode = Video(nb = "e2", enTitle = "Pilot", season = "1", episodeNummer = "2", imgMediumThumbObjUrl = "e2.jpg")
    private val nextEpisode = Video(nb = "e3", season = "1", episodeNummer = "3")

    @Test fun `a saved place carries the show's picture and numbers, and the video's own title when the page has none`() {
        val e = progressAt(episode, "", show, positionMs = 600_000, durationMs = 2_400_000, session = 7, now = 1_000)
        assertEquals("e2", e.videoId)
        assertEquals(600_000, e.positionMs)
        assertEquals(2_400_000, e.durationMs)
        assertEquals(1_000, e.updatedAt)
        assertEquals("Pilot", e.title)
        assertEquals("show.jpg", e.image)
        assertEquals("s1", e.seriesId)
        assertEquals(1, e.season)
        assertEquals(2, e.episode)
        assertEquals(7, e.session)
        assertFalse(e.upNext)
        val film = progressAt(episode, "The Show", null, 0, 1, 0, 0)
        assertEquals("The Show", film.title)
        assertEquals("e2.jpg", film.image)                   // no show: its own picture
        assertNull(film.seriesId)
    }

    @Test fun `up next lands just after the finished one, with no length, the show's picture first`() {
        val n = upNextOf(nextEpisode, "The Show", show, episode, now = 1_000)
        assertEquals("e3", n.videoId)
        assertEquals(1_001, n.updatedAt)
        assertEquals(0, n.positionMs)
        assertEquals(0, n.durationMs)
        assertTrue(n.upNext)
        assertEquals("show.jpg", n.image)
        assertEquals(3, n.episode)
        assertEquals("e2.jpg", upNextOf(nextEpisode, "", null, episode, 0).image)   // then its own, then the current one's
        assertNull(upNextOf(nextEpisode, "", null, null, 0).image)
    }

    @Test fun `a finished episode writes its next one up next, unless that one is already under way`() {
        val done = ProgressEntry(videoId = "e2", positionMs = 100, durationMs = 100)
        val next = ProgressEntry(videoId = "e3", upNext = true)
        assertEquals(listOf(done, next), finishWrite(done, next, nextNow = null))
        assertEquals(listOf(done, next), finishWrite(done, next, ProgressEntry(videoId = "e3", positionMs = 10_000, durationMs = 100_000)))
        assertEquals(listOf(done), finishWrite(done, next, ProgressEntry(videoId = "e3", positionMs = 40_000, durationMs = 100_000)))
        assertEquals(listOf(done), finishWrite(done, null, null))
    }

    @Test fun `intros are ranges in the first half, the credits one in the last fifth running to the end`() {
        val hour = 3_600_000L
        val sc = scenesOf(listOf(30L..90L, 30L..90L, 3000L..3600L, -5L..20L, 100L..101L, 200L..900L, 2000L..2100L, 3000L..3700L), hour)
        assertEquals(listOf(30L..90L), sc.intros)            // one of the two copies; the rest: negative, too short, too long, past half
        assertEquals(3_000_000L, sc.creditsAtMs)
        assertEquals(0L, scenesOf(listOf(3000L..3200L), hour).creditsAtMs)     // not running to the end: no credits
        assertEquals(listOf(10L..40L, 1200L..1300L), scenesOf(listOf(1200L..1300L, 10L..40L), hour).intros)   // in order
        assertEquals(3_000_000L, scenesOf(listOf(3000L..3602L), hour).creditsAtMs)   // up to 2 s past the end is kept
        assertEquals(0L, scenesOf(listOf(3000L..3603L), hour).creditsAtMs)           // 3 s past: not this file's
    }

    private fun sub(name: String, type: String = "", ext: String = "srt") = Subtitle(name, type, ext, "https://x/$name.$ext")

    @Test fun `a title starts with its show's last subtitle, else Arabic when subtitles are on, else none`() {
        val subs = listOf(sub("English"), sub("Arabic"), sub("French", ext = "vtt"))
        assertEquals(1, startingSubtitle(subs, enabled = true, showChoice = null))
        assertEquals(-1, startingSubtitle(subs, enabled = false, showChoice = null))
        assertEquals(0, startingSubtitle(listOf(sub("English"), sub("French")), enabled = true, showChoice = null))
        assertEquals(-1, startingSubtitle(emptyList(), enabled = true, showChoice = null))
        assertEquals(-1, startingSubtitle(subs, enabled = true, showChoice = "off"))
        assertEquals(2, startingSubtitle(subs, enabled = true, showChoice = "French · VTT"))
        assertEquals(2, startingSubtitle(subs, enabled = false, showChoice = "French · VTT"))   // the show's choice wins
        assertEquals(2, startingSubtitle(subs, enabled = true, showChoice = "French · SRT"))   // same name, other format
        assertEquals(1, startingSubtitle(subs, enabled = true, showChoice = "German · SRT"))   // gone: the default
    }

    @Test fun `a title opened to resume goes on a little earlier after a long break, and asks only when told to`() {
        val now = 10 * 3_600_000L
        val underWay = ProgressEntry(videoId = "e", positionMs = 600_000, durationMs = 2_400_000, updatedAt = now - 2 * 3_600_000L)
        assertEquals(StartAt.Begin(590_000), whereToStart(Start.RESUME, underWay, now))           // 2 hours away: 10 s back
        assertEquals(StartAt.Ask(590_000), whereToStart(Start.ASK, underWay, now))
        assertEquals(StartAt.Begin(600_000), whereToStart(Start.RESUME, underWay.copy(updatedAt = now - 60_000), now))
        assertEquals(StartAt.Begin(42_000), whereToStart(42_000, underWay, now))                  // a place given: there
        assertEquals(StartAt.Begin(0), whereToStart(Start.ASK, null, now))                        // nothing saved: nothing to ask
        val rewound = ProgressEntry(videoId = "e", positionMs = 12_000, durationMs = 2_400_000, updatedAt = now, kept = true)
        assertEquals(StartAt.Begin(12_000), whereToStart(Start.ASK, rewound, now))                // goes on from there, no question
        val done = ProgressEntry(videoId = "e", positionMs = 2_400_000, durationMs = 2_400_000, updatedAt = now)
        assertEquals(StartAt.Begin(0), whereToStart(Start.RESUME, done, now))                     // finished: from the start
    }

    @Test fun `after a pause it steps back only when you were away or the pause was long`() {
        assertEquals(0, stepBackAfterPause(29 * 60_000L, away = false))
        assertEquals(5_000, stepBackAfterPause(30 * 60_000L, away = false))
        assertEquals(10_000, stepBackAfterPause(2 * 3_600_000L, away = false))
        assertEquals(5_000, stepBackAfterPause(10_000, away = true))
        assertEquals(10_000, stepBackAfterPause(3_600_000L, away = true))
    }

    @Test fun `a file that stops before nine tenths was cut short`() {
        assertTrue(cutShort(899, 1_000))
        assertFalse(cutShort(900, 1_000))
        assertFalse(cutShort(10, 0))                          // no length known: not cut short
    }
}
