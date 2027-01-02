package com.cinematv.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cinematv.app.CinemaApp
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.ProgressEntry
import com.cinematv.app.ui.Labels
import com.cinematv.app.ui.Strings
import com.cinematv.app.ui.components.BannerCard
import com.cinematv.app.ui.components.CardBadge
import com.cinematv.app.ui.components.CardProgress
import com.cinematv.app.ui.components.FitName
import com.cinematv.app.ui.components.PosterBanner
import com.cinematv.app.ui.components.RowTitle
import com.cinematv.app.ui.components.cardName
import com.cinematv.app.ui.components.Covers
import com.cinematv.app.ui.components.DialogAction
import com.cinematv.app.ui.components.EmptyState
import com.cinematv.app.ui.components.ErrorState
import com.cinematv.app.ui.components.MediaRow
import com.cinematv.app.ui.components.RoomFollows
import com.cinematv.app.ui.components.RoomLight
import com.cinematv.app.ui.components.SkeletonRows
import com.cinematv.app.ui.components.AppDialog
import com.cinematv.app.ui.components.roomBackground
import com.cinematv.app.ui.screens.ContinueRow
import com.cinematv.app.ui.screens.friendly
import com.cinematv.app.ui.screens.HeaderInfo
import com.cinematv.app.ui.screens.HeroBackdrop
import com.cinematv.app.ui.screens.HomeHeader
import com.cinematv.app.ui.screens.LoginScreen
import com.cinematv.app.ui.screens.homeHeaderHeight
import com.cinematv.app.ui.screens.releaseNotes
import com.cinematv.app.ui.screens.updateSubtitle
import com.cinematv.app.ui.screens.WhatsNew
import com.cinematv.app.ui.t
import com.cinematv.app.ui.theme.C
import com.cinematv.app.ui.theme.CinemaTheme
import com.cinematv.app.ui.theme.Txt
import com.cinematv.app.ui.theme.Ui
import com.cinematv.app.update.UpdateInfo
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import androidx.compose.ui.test.junit4.createComposeRule

/**
 * The screens less often seen, in English and Arabic: Continue watching (episodes, a film, Up next, part-watched),
 * long titles and titles with no picture, loading, an error and nothing found, the pop-ups (an update, leaving) and
 * signing in.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class StatesShots {
    @get:Rule val compose = createComposeRule()

    @Before fun darkRoom() = runBlocking { RoomLight.reset(); Covers.reset() }

    @After fun english() { Strings.arabic = false }

    @Composable
    private fun Page(arabic: Boolean, content: @Composable BoxScope.() -> Unit) {
        val input = LocalInputModeManager.current
        SideEffect { input.requestInputMode(InputMode.Keyboard) }
        CompositionLocalProvider(LocalLayoutDirection provides if (arabic) LayoutDirection.Rtl else LayoutDirection.Ltr) {
            CinemaTheme { Box(Modifier.fillMaxSize().roomBackground()) { content() } }
        }
    }

    // ---------------------------------------------------------------- Continue watching

    /**
     * Continue watching: episodes with their own pictures and names (as TVmaze gives them), one with no picture of
     * its own (its show's card), a film with only its poster, Up next; under it History's cards (as its grid draws
     * them, a cell wide) for titles with only a poster: a film part-watched, a show at an episode part-watched, Up
     * next, watched. Checks that no time is written over a poster (1.62 wrote it over the poster's bottom), and that
     * a long name stops before the card's badge (1.62 ran it under UP NEXT, WATCHED).
     */
    private fun continueWatching(arabic: Boolean, name: String) {
        Strings.arabic = arabic
        val now = 1_798_142_400_000L
        val repo = CinemaApp.instance.repo
        fun ep(
            i: Int, s: Int, e: Int, at: Float, upNext: Boolean = false, still: String? = null, en: String? = null, ar: String? = null,
            long: Boolean = false,
        ) = Fake.video(i).let { f ->
            val v = if (long) f.copy(enTitle = LONG_SHOW_EN, arTitle = LONG_SHOW_AR) else f
            val id = "ep${i}x$e"
            repo.catalog.seedForTests(v)        // the show, as Home has it by then
            repo.episodeLooks.seedLookForTests(id, arabic, still, if (arabic) ar else en, 2_700)
            ProgressEntry(
                videoId = id, positionMs = (at * 2_700_000).toLong(), durationMs = 2_700_000, updatedAt = now - i * 60_000,
                title = if (arabic) v.arTitle!! else v.enTitle!!, image = Fake.poster(i), seriesId = v.id, season = s, episode = e, upNext = upNext,
            )
        }
        val filmVideo = Fake.video(4).also { repo.catalog.seedForTests(it) }
        val film = ProgressEntry(videoId = filmVideo.id, positionMs = 3_100_000, durationMs = 6_840_000, updatedAt = now - 30 * 60_000,
            title = if (arabic) filmVideo.arTitle!! else filmVideo.enTitle!!, image = Fake.poster(4))
        val items = listOf(
            ep(1, 1, 3, 0.4f, still = Fake.backdrop(1), en = "Glass Harbour", ar = "ميناء الزجاج"),
            film,
            ep(3, 2, 1, 0f, upNext = true, still = Fake.backdrop(3), en = "First Light", ar = "الضوء الأول", long = true),
            ep(6, 1, 8, 0.85f),
            ep(8, 3, 12, 0.1f, still = Fake.backdrop(8), en = "Ashes", ar = "رماد"),
        )
        val L = Labels
        val show = Fake.video(1)
        compose.setContent {
            Page(arabic) {
                Column(Modifier.padding(top = 120.dp)) {
                    ContinueRow(items, ar = arabic, onClick = {})
                    RowTitle(t("History"))
                    Row(Modifier.padding(start = Ui.Edge), horizontalArrangement = Arrangement.spacedBy(Ui.Gap)) {
                        val cell = 201.dp   // History's grid: four cards to a line
                        BannerCard(filmVideo, arabic, width = cell, time = L.minutesLeft(film), progress = film.fraction, titleTop = true) {}
                        BannerCard(show, arabic, width = cell, label = L.episode(2, 4), time = "18" + t("m left"), progress = 0.6f, titleTop = true) {}
                        BannerCard(Fake.video(5), arabic, width = cell, badge = t("UP NEXT"), label = L.episode(1, 6), titleTop = true) {}
                        BannerCard(
                            Fake.video(7).copy(nb = "97007", enTitle = longEn, arTitle = longAr), arabic, width = cell,
                            badge = t("WATCHED"), badgeIcon = Icons.Default.CheckCircle, titleTop = true,
                        ) {}
                    }
                }
            }
        }
        compose.shoot(name, 2_400)
        // the film's time (Continue watching, History) stays beside its poster, never on it
        assertEquals("both of the film's times are beside its posters", 2 to 0, overlaps(L.minutesLeft(film), cardName(filmVideo, arabic)))
        // History's show at an episode: beside its poster there's room for the episode and the bar, not the time
        assertTrue("no time beside the episode and the poster", compose.onAllNodes(hasText("18" + t("m left")), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        assertTrue("the episode shows", compose.onAllNodes(hasText(L.episode(2, 4)), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        // the long names (Up next on Continue watching, Watched on History) stop before their cards' badges
        val (pairs, over) = besideBadges(listOf(if (arabic) "المملكة" else "Kingdom", if (arabic) "الاستثنائية" else "Extraordinary"))
        assertTrue("the long names share their band with badges ($pairs)", pairs >= 2)
        assertEquals("no long name runs under a badge", 0, over)
    }

    /** (name, badge) pairs in the same band, and how many overlap: names with any of [words], badges UP NEXT and WATCHED. */
    private fun besideBadges(words: List<String>): Pair<Int, Int> {
        fun bounds(m: androidx.compose.ui.test.SemanticsMatcher) = compose.onAllNodes(m, useUnmergedTree = true).fetchSemanticsNodes().map { it.boundsInRoot }
        val names = words.flatMap { bounds(hasText(it, substring = true)) }
        val badges = bounds(hasText(t("UP NEXT"))) + bounds(hasText(t("WATCHED")))
        var pairs = 0
        var over = 0
        for (a in names) for (b in badges) if (a.top < b.bottom && b.top < a.bottom) {
            pairs++
            if (a.left < b.right && b.left < a.right) over++
        }
        return pairs to over
    }

    /** The check above can tell: a long name in its 1.62 box (three quarters of the card) runs under the badge. */
    @Test fun nameBesideBadge() {
        compose.setContent {
            Page(false) {
                Box(Modifier.padding(Ui.PageStart).width(Ui.Wide).aspectRatio(16f / 9f)) {
                    FitName(
                        longEn, Txt.bannerNameSmall,
                        Modifier.align(Alignment.TopStart).fillMaxWidth(0.75f).fillMaxHeight(0.5f).padding(start = 10.dp, top = 9.dp, bottom = 9.dp, end = 10.dp),
                    )
                    CardBadge(t("WATCHED"), Modifier.align(Alignment.TopEnd).padding(8.dp), icon = Icons.Default.CheckCircle)
                }
            }
        }
        compose.settle(1_400)
        assertEquals("as 1.62 drew it: the name under the badge", 1 to 1, besideBadges(listOf("Extraordinary")))
    }

    /**
     * (time on a card, poster of the same card) pairs: how many, and how many of them overlap. Every card showing
     * [time] whose poster is described as [poster] (the cards' own pieces, not the card as a whole).
     */
    private fun overlaps(time: String, poster: String): Pair<Int, Int> {
        val posters = compose.onAllNodes(hasContentDescription(poster), useUnmergedTree = true).fetchSemanticsNodes().map { it.boundsInRoot }
        val times = compose.onAllNodes(hasText(time), useUnmergedTree = true).fetchSemanticsNodes().map { it.boundsInRoot }
        var pairs = 0
        var over = 0
        for (a in times) for (b in posters) if (a.top < b.bottom && b.top < a.bottom) {
            pairs++
            if (a.left < b.right && b.left < a.right) over++
        }
        return pairs to over
    }

    /**
     * The check above can tell: the same card drawn as 1.62 drew it (the bar and time across the whole card) has its
     * time on the poster; drawn now, beside it.
     */
    @Test fun timeBesidePoster() {
        compose.setContent {
            Page(false) {
                Column(Modifier.padding(Ui.PageStart), verticalArrangement = Arrangement.spacedBy(Ui.Gap)) {
                    for ((time, beside) in listOf("62m left" to false, "61m left" to true)) {
                        Box(Modifier.width(Ui.Wide).aspectRatio(16f / 9f)) {
                            PosterBanner(listOf(Fake.poster(4)), "Red Season $time", titleTop = true)
                            CardProgress(0.45f, time, Modifier.align(Alignment.BottomStart), poster = { beside })
                        }
                    }
                }
            }
        }
        compose.settle(1_400)
        assertEquals("as 1.62 drew it: the time on the poster", 1 to 1, overlaps("62m left", "Red Season 62m left"))
        assertEquals("now: beside it", 1 to 0, overlaps("61m left", "Red Season 61m left"))
    }

    /**
     * Cards built from a poster (a title with no wide picture): the poster's colours softly blurred behind it. 1.63
     * stretched the poster decoded at 12×18 with no blur, and on the TV it showed as bands and blotches (the owner,
     * 24 Dec). A poster with hard light and dark (a lit doorway in a dark wall: the worst case) and two of the usual
     * ones, at a card's size, then the first again twice as big (the blur stretched twice as far).
     */
    @Test fun posterCards() {
        val posters = listOf(Fake.doorway() to "The Narrow Door", Fake.poster(9) to "Grey Matter", Fake.poster(0) to "The Long Horizon")
        compose.setContent {
            Page(false) {
                Column(Modifier.padding(Ui.PageStart), verticalArrangement = Arrangement.spacedBy(Ui.Gap)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Ui.Gap)) {
                        for ((poster, name) in posters) Box(Modifier.width(Ui.Wide).aspectRatio(16f / 9f).clip(Ui.ShapeM)) {
                            PosterBanner(listOf(poster), name)
                        }
                    }
                    Box(Modifier.width(Ui.Wide * 2).aspectRatio(16f / 9f).clip(Ui.ShapeM)) {
                        PosterBanner(listOf(posters[0].first), posters[0].second)
                    }
                }
            }
        }
        compose.shoot("76-poster-cards", 1_600)
    }

    @Test fun continueWatchingEnglish() = continueWatching(false, "50-continue-watching")

    @Test fun continueWatchingArabic() = continueWatching(true, "51-continue-watching-ar")

    // ---------------------------------------------------------------- long titles, no picture

    private val longEn = "The Extraordinary Adventures of the Lighthouse Keeper and the Stranger from the Sea"
    private val longAr = "المغامرات الاستثنائية لحارسة المنارة والغريب القادم من البحر البعيد"
    private val LONG_SHOW_EN = "Roots Beneath the Old Kingdom and the Fallen Crown"
    private val LONG_SHOW_AR = "جذور تحت المملكة القديمة والتاج الساقط"

    private fun longTitles(arabic: Boolean, name: String) {
        Strings.arabic = arabic
        val hero = Fake.video(5).copy(nb = "95005", enTitle = longEn, arTitle = longAr)
        // no picture at all (Cinemana has none): the card shows the name on its own
        val bare = listOf(
            Fake.video(6).copy(nb = "96006", imgObjUrl = null),
            Fake.video(7).copy(nb = "96007", enTitle = "A", arTitle = "أ", imgObjUrl = null),
            Fake.video(8).copy(nb = "96008", enTitle = longEn, arTitle = longAr, imgObjUrl = null),
        )
        compose.setContent {
            Page(arabic) {
                RoomFollows(remember { mutableStateOf(hero) })
                HeroBackdrop(hero)
                Column {
                    HomeHeader(
                        HeaderInfo(key = "h", video = hero, showId = hero.id, isShow = hero.isSeries, resolved = true),
                        arabic, Modifier.fillMaxWidth().height(homeHeaderHeight()),
                    )
                    MediaRow(t("Featured"), listOf(hero) + bare + Fake.videos(1, 4), arabic, onFocus = {}, onClick = {})
                }
            }
        }
        compose.shoot(name, 2_400)
    }

    @Test fun longTitlesEnglish() = longTitles(false, "52-long-titles")

    @Test fun longTitlesArabic() = longTitles(true, "53-long-titles-ar")

    // ---------------------------------------------------------------- loading, error, nothing found

    private fun states(arabic: Boolean, name: String) {
        Strings.arabic = arabic
        compose.setContent {
            Page(arabic) {
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxHeight().padding(start = 48.dp, top = 40.dp)) { SkeletonRows(3) }
                    // (the page's own margin at its end, as the search page has)
                    Column(Modifier.weight(1f).fillMaxHeight().padding(start = 24.dp, end = Ui.Edge)) {
                        Box(Modifier.weight(1f)) {
                            ErrorState(t("Couldn't load Cinemana. Check your connection (the service is only reachable from some networks).")) {}
                        }
                        Box(Modifier.weight(1f).background(C.Surface)) {
                            EmptyState(Icons.Default.Search, t("Nothing found for") + " " + Labels.quoted(if (arabic) "الأفق" else "horizon"), note = t("Keep typing to search"))
                        }
                    }
                }
            }
        }
        compose.shoot(name, 1_600)
    }

    @Test fun statesEnglish() = states(false, "54-states")

    /** A page that couldn't load because Cinemana answered with nothing in it: the message, and under it what failed. */
    private fun emptyAnswer(arabic: Boolean, name: String) {
        Strings.arabic = arabic
        compose.setContent {
            Page(arabic) { ErrorState(java.io.EOFException("End of input at line 1 column 1 path \$").friendly()) {} }
        }
        compose.shoot(name, 1_600)
    }

    @Test fun emptyAnswerEnglish() = emptyAnswer(false, "78-empty-answer")

    @Test fun emptyAnswerArabic() = emptyAnswer(true, "79-empty-answer-ar")

    @Test fun statesArabic() = states(true, "55-states-ar")

    // ---------------------------------------------------------------- pop-ups

    /**
     * A test build offered (Settings → About → Test builds on): the pop-up as the TV draws it, its notes as the dev
     * build's release gives them (WHATS_NEW.md), from a fixed version (the renders' own one changes with every run).
     */
    @Test fun updateDialog() {
        val info = UpdateInfo(versionCode = 283, build = 183, apkUrl = "", testBuild = true, notes = """
            - Settings → About → Test builds: lets this TV try new versions before they're released
            - Continue watching and History: the time left stays beside a poster, never written on it
            - Arabic: searched words in Arabic quotation marks
        """.trimIndent())
        compose.setContent {
            Page(false) {
                AppDialog(
                    t("Test build available"), subtitle = updateSubtitle("1.62.175", info),
                    actions = listOf(DialogAction(t("Install"), Icons.Default.SystemUpdate) {}, DialogAction(t("Later"), Icons.Default.Schedule) {}),
                    body = { Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) { WhatsNew(releaseNotes(info.notes)) } },
                )
            }
        }
        compose.shoot("56-update-dialog", 1_400)
    }

    // ---------------------------------------------------------------- signing in

    /** The sign-in screen (the first screen of a new TV): English, and Arabic with its lines spaced for Arabic. */
    @Test fun signIn() {
        compose.setContent { Page(false) { LoginScreen {} } }
        compose.shoot("60-sign-in", 1_400)
    }

    @Test fun signInArabic() {
        Strings.arabic = true
        compose.setContent { Page(true) { LoginScreen {} } }
        compose.shoot("61-sign-in-ar", 1_400)
    }

    // ---------------------------------------------------------------- Settings → About → Performance (test builds)

    @Test fun performanceSpeed() = performance(false, 0, "85-performance-speed")
    @Test fun performanceMemory() = performance(false, 1, "86-performance-memory")
    @Test fun performanceInternet() = performance(false, 2, "87-performance-internet")
    @Test fun performanceStalls() = performance(false, 3, "91-performance-stalls")
    @Test fun performanceRest() = performance(false, 4, "96-performance-rest")
    @Test fun performanceArabic() = performance(true, 0, "88-performance-speed-ar")
    @Test fun performanceInternetArabic() = performance(true, 2, "89-performance-internet-ar")

    /** Made-up numbers, as full as the page gets (each tab must fit one photo). */
    private fun performance(arabic: Boolean, tab: Int, name: String) {
        Strings.arabic = arabic
        fun frames(n: Int) = com.cinematv.app.perf.FramesNow(n, 0.123f, 0.041f, 31f, 412f)
        fun lane(n: Int) = com.cinematv.app.perf.LaneNow(n, n / 2, n / 4, n / 4, 2, n * 90_000L, 210f, 912f)
        val now = com.cinematv.app.perf.PerfNow(
            version = "1.67-dev.240", android = "9", tv = "AFTGAZL", at = 1_798_740_000_000L, usedMs = 7_500_000L, refreshHz = 59.94f,
            starts = listOf(com.cinematv.app.perf.Start('C', 3_420, 610, 930, 2_760), com.cinematv.app.perf.Start('C', 3_180, 580, 900, 2_510),
                com.cinematv.app.perf.Start('W', 940), com.cinematv.app.perf.Start('W', 890), com.cinematv.app.perf.Start('R', 120)),
            answers = com.cinematv.app.perf.SpreadNow(842, 34f, 71f, 390f), pages = com.cinematv.app.perf.SpreadNow(37, 180f, 460f, 1_310f),
            moving = frames(8_214), frames = listOf("" to 61_402, "home" to 30_120, "starting" to 163, "title" to 9_842, "player" to 8_120, "search" to 4_410, "movies" to 3_911, "mylist" to 2_204, "settings" to 1_508, "person" to 802, "history" to 485).map { it.first to frames(it.second) }, frozen = 3,
            heapMb = 96, peakHeapMb = 171, limitMb = 192, nativeMb = 88, peakNativeMb = 140, totalMb = 402, peakTotalMb = 611, graphicsMb = 0,
            gcCount = 214, gcMs = 9_840, gcWaitedMs = 412, cpuShare = 38.4f, ownShare = 0.21f, threads = 61,
            stretches = List(12) { com.cinematv.app.perf.Stretch((it + 1) * 625_000L, 625_000L, 90 + it * 4, 380 + it * 9, 240_000L, 3_000, 90 + it, (it + 1) * 41_000_000L) },
            pictures = listOf("Cards" to lane(2_410), "Backgrounds" to lane(312), "Made ahead" to lane(148)), pictureMemoryMb = 42 to 48, pictureTvMb = 318,
            requests = listOf("Cinemana" to lane(204), "Pictures" to lane(910), "Videos" to lane(1_802), "TMDB" to lane(96)), connections = 41, repeated = 27,
            repeatedTop = listOf("cinemana/allVideoInfo/id" to 11, "cinemana/videoSeason/id" to 8, "cinemana/transcoddedFiles/id" to 4, "themoviedb/#/tv" to 3, "cinemana/categories" to 1),
            stalls = List(12) { i ->
                com.cinematv.app.perf.Stall(com.cinematv.app.perf.Moment.values()[(i + 2) % 6], if (i % 6 in 2..3) 340 + i else -1, listOf("home", "title", "movies")[i % 3], 558 - i * 30, 12, 40 + i, if (i % 2 == 0) 320 - i * 8 else 112, if (i % 2 == 1) 260 - i * 6 else 18,
                    queued = 14 + i, work = if (i == 5) null else com.cinematv.app.perf.Work(com.cinematv.app.perf.WorkKind.values()[i % 9], listOf("BannerArt", "HomeViewModel.prefetchImages", "SubtitleText", "MediaRow")[i % 4]))
            },
            works = List(9) { i -> com.cinematv.app.perf.Work(com.cinematv.app.perf.WorkKind.values()[i], listOf("BannerArt", "HomeViewModel.prefetchImages", "SubtitleText", "MediaRow")[i % 4]) to List(6) { 2_140 - i * 210 + it } },
            rests = listOf("home" to 60, "series" to 58).map { (p, n) -> com.cinematv.app.perf.Rest(
                p, n, n * 3, List(6) { i -> (if (i == 1) null else com.cinematv.app.perf.Work(com.cinematv.app.perf.WorkKind.values()[i], listOf("BannerArt", "HomeViewModel.prefetchImages", "SubtitleText", "MediaRow")[i % 4])) to 46 - i * 8 },
                List(6) { i -> listOf("InfiniteTransition.onFrame", "Transition.onFrame · HeroBackdrop", "SuspendAnimationKt.updateState · CardTitleText")[i % 3] to n * 2 - i * 9 }, listOf("a long name", "placeholders"), listOf("AndroidComposeView" to n, "View" to 2), 97, 3, 2,
            ) },
            downloadedAgain = 112, picturesDownloaded = 726,
            moments = com.cinematv.app.perf.Moment.values().map { m -> com.cinematv.app.perf.MomentNow(m, frames(2_974), 184, listOf(12, 140, 620, 2_310, 240, 1_180, 890)) },
        )
        compose.setContent { Page(arabic) { com.cinematv.app.perf.PerfPage(now, open = tab) {} } }
        compose.shoot(name, 1_400)
    }

    @Test fun exitDialogArabic() {
        Strings.arabic = true
        compose.setContent {
            Page(true) {
                AppDialog(
                    t("Exit Cinemana?"),
                    actions = listOf(DialogAction(t("Stay"), Icons.Default.PlayArrow) {}, DialogAction(t("Exit"), Icons.Default.Close) {}),
                )
            }
        }
        compose.shoot("57-exit-dialog-ar", 1_400)
    }
}
