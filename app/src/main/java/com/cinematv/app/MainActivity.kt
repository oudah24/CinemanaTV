package com.cinematv.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.cinematv.app.data.repo.AppSettings
import com.cinematv.app.data.repo.Trailer
import com.cinematv.app.perf.Perf
import com.cinematv.app.perf.PerfScreen
import com.cinematv.app.player.PlayerScreen
import com.cinematv.app.player.Reopening
import com.cinematv.app.player.Start
import com.cinematv.app.player.TrailerScreen
import com.cinematv.app.tv.WatchNext
import kotlinx.coroutines.launch
import com.cinematv.app.ui.Strings
import com.cinematv.app.ui.screens.DetailsScreen
import com.cinematv.app.ui.screens.GroupGridScreen
import com.cinematv.app.ui.screens.LoginScreen
import com.cinematv.app.ui.screens.MainScreen
import com.cinematv.app.ui.screens.PersonScreen
import com.cinematv.app.ui.screens.UpdatePrompt
import com.cinematv.app.ui.screens.CrashNotice
import com.cinematv.app.ui.components.OverlayHost
import com.cinematv.app.ui.components.PageMove
import com.cinematv.app.ui.theme.C
import com.cinematv.app.ui.theme.CinemaTheme
import com.cinematv.app.ui.theme.Motion

object Routes {
    const val LOGIN = "login"
    const val MAIN = "main"
    /** Settings → About → Performance (development builds: [Perf]). */
    const val PERFORMANCE = "performance"
    fun details(id: String) = "details/$id"
    /** start: Start.RESUME (silent resume), Start.ASK (ask resume / start over), or a position in ms. */
    fun player(id: String, start: Long = Start.RESUME) = "player/$id/$start"
    fun group(id: String, title: String) = "group/$id/${Uri.encode(title.ifBlank { " " })}"
    /** [photos]: the ones the card that opened it had (the page tries them after Cinemana's; read back as they are). */
    fun person(id: String, name: String, photos: List<String> = emptyList()) = "person/$id/${Uri.encode(name.ifBlank { " " })}" +
        (photosArg(photos)?.let { "?photos=" + Uri.encode(it) } ?: "")
    /**
     * The photos as one value, a line each: an address may hold a space (Cinemana's do, see `cleanUrl`), never a line
     * break (they were split at spaces, losing such an address, the reviewer's find, 25 Dec). Null: none.
     */
    internal fun photosArg(photos: List<String>): String? = photos.filter { it.isNotBlank() }.takeIf { it.isNotEmpty() }?.joinToString("\n")
    /** The photos back from the page's address (decoded once by the navigation already). */
    internal fun photosFrom(arg: String?): List<String> = arg.orEmpty().split('\n').filter { it.isNotBlank() }
    /**
     * A title's trailer, with the title's picture (shown while a YouTube trailer is paused). The values
     * come back decoded, so they're read as they are; empty ones are left out.
     */
    fun trailer(t: Trailer, title: String, picture: String?) = buildString {
        append("trailer?title=").append(Uri.encode(title.ifBlank { " " }))
        t.file?.let { append("&file=").append(Uri.encode(it)) }
        if (t.youtube.isNotEmpty()) append("&yt=").append(Uri.encode(t.youtube.joinToString(",")))
        picture?.let { append("&pic=").append(Uri.encode(it)) }
    }
}

/** Pages fading through: how long the page you leave takes to fade before the next one comes in (ms). */
private const val FADE_THROUGH_MS = 90

/** Kept with the window's state: it was on a page that plays ([Reopening]). */
private const val PLAYING = "cinema.playing"

class MainActivity : ComponentActivity() {
    /** A card picked in the TV's own Continue watching row, waiting to be opened (see [WatchNext]). */
    private var link by mutableStateOf<WatchNext.Link?>(null)
    /** Back, as the Back key does it (a Back kept during a page's opening: [PageMove.backKey]). */
    private val goBack: () -> Unit = { onBackPressedDispatcher.onBackPressed() }
    /** This window's way to open a title's page, for the quick-options panel ([AppNav]). */
    private var openDetails: ((String) -> Unit)? = null
    private var openPage: (String) -> Unit = {}
    /** The page this window is on (its address as the app's pages are declared), and its way back to Home. */
    private var pageNow: () -> String? = { null }
    private var toHome: () -> Unit = {}
    /** The sleep timer ran out on the video on screen: once the TV sleeps (or the app is left), the app is back on Home. */
    private var asleep = false

    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        // (something was playing and the app was closed since: Home, never that page again: see Reopening)
        val kept = savedInstanceState != null
        val afresh = Reopening.afresh(kept, savedInstanceState?.getBoolean(PLAYING) == true, alive = remaking)
        val follows = Reopening.follows(kept, (intent?.flags ?: 0) and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0)
        remaking = false
        super.onCreate(if (afresh) null else savedInstanceState)
        val app = application as CinemaApp
        if (Perf.on) Perf.windowMade(this, home = afresh && app.auth.isLoggedIn && !(follows && WatchNext.linkFrom(intent) != null))
        // a window opened fresh starts as the app does (not one Android recreates with its state, nor one over another)
        UiSession.opened(this, fresh = afresh)
        if (follows) link = WatchNext.linkFrom(intent)
        // Read the settings once before the first frame, so an Arabic app is right-to-left from the
        // start (no first frame in English layout that is then drawn all over again).
        val initial = kotlinx.coroutines.runBlocking { runCatching { app.stores.currentSettings() }.getOrDefault(AppSettings()) }
        Strings.arabic = initial.arabicUi
        // a Back pressed while a title's page was opening: back from it as soon as it's open
        PageMove.backKey = goBack
        setContent {
            val settings by app.stores.settings.collectAsStateWithLifecycle(initial)
            SideEffect { Strings.arabic = settings.arabicUi }
            // every list glides like Home's rows (pages with a way of their own set it themselves)
            val toolkitSpec = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
            val glide = remember(toolkitSpec) { com.cinematv.app.ui.components.GlideInView(toolkitSpec) }
            CompositionLocalProvider(
                LocalLayoutDirection provides if (settings.arabicUi) LayoutDirection.Rtl else LayoutDirection.Ltr,
                androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides glide,
            ) {
                CinemaTheme {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(C.Bg)
                            // One press of Back always means "back" (the toolkit otherwise spends the first
                            // press just clearing the highlight on TV remotes).
                            .onPreviewKeyEvent { e ->
                                // a page opening or closing (a fraction of a second): keys wait, so a second press
                                // never opens a page twice or moves the highlight under the move; Back is kept
                                // (it stops an opening, or goes back once the page is open)
                                if (Perf.on && !PageMove.running) e.nativeKeyEvent.let { Perf.key(it.keyCode, it.eventTime, it.repeatCount, down = e.type == KeyEventType.KeyDown) }
                                if (PageMove.running) {
                                    if (e.type == KeyEventType.KeyUp && e.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_BACK) PageMove.backPressed()
                                    return@onPreviewKeyEvent true
                                }
                                if (e.type == KeyEventType.KeyDown) com.cinematv.app.ui.components.KeyLog.record(e.nativeKeyEvent.keyCode, e.nativeKeyEvent.repeatCount)
                                if (e.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
                                    if (e.type == KeyEventType.KeyUp) onBackPressedDispatcher.onBackPressed()
                                    true
                                }
                                // a pop-up is open but the highlight is on the page behind: the key brings it
                                // back to the pop-up instead of moving things behind it
                                else if (e.type == KeyEventType.KeyDown && com.cinematv.app.ui.components.OpenDialogs.reclaim()) true
                                else false
                            }
                    ) {
                        val nav = rememberNavController()
                        // (which page the frames measured belong to; the side menu's pages say so themselves: MainScreen)
                        if (Perf.on) LaunchedEffect(nav) {
                            nav.addOnDestinationChangedListener { _, to, _ ->
                                when (val route = to.route.orEmpty().substringBefore('/').substringBefore('?')) {
                                    Routes.MAIN -> Perf.main()
                                    "details" -> Perf.page("title")
                                    "group" -> Perf.page("list")
                                    else -> Perf.page(route)
                                }
                            }
                        }
                        // A title's page opens with the staged move (see PageMove): from Home, the title's big picture
                        // and logo glide from Home's top to their places on the page, its words rising in from Home's.
                        val openTitle: (String) -> Unit = { id ->
                            PageMove.open(id, { nav.navigate(Routes.details(id)) }, PageMove.homeLogo, PageMove.homePicture, PageMove.homeText)
                        }
                        // (from any other page: one fade through, the title's page rising in)
                        val openTitlePlain: (String) -> Unit = { id -> PageMove.open(id, { nav.navigate(Routes.details(id)) }) }
                        androidx.compose.runtime.SideEffect {
                            openDetails = openTitle
                            openPage = { nav.navigate(it) }
                            pageNow = { nav.currentBackStackEntry?.destination?.route }
                            toHome = { nav.popBackStack(Routes.MAIN, inclusive = false) }
                            com.cinematv.app.ui.components.AppNav.use(this@MainActivity, openPage, openTitle)
                        }
                        val openPerson: (String, String, List<String>) -> Unit = { id, name, photos -> nav.navigate(Routes.person(id, name, photos)) }
                        NavHost(
                            nav, startDestination = if (app.auth.isLoggedIn) Routes.MAIN else Routes.LOGIN,
                            // Pages fade through: the page you leave fades quickly, then the next one fades in (opening
                            // with a gentle zoom), one after the other, never two busy pages mixed; in the app's own
                            // timings (Motion), light enough for Fire TV sticks. A title's page opened or closed with
                            // the staged move has none (the move does it, behind its curtain).
                            enterTransition = {
                                if (PageMove.switching) EnterTransition.None
                                else fadeIn(tween(Motion.IN_MS, delayMillis = FADE_THROUGH_MS)) +
                                    scaleIn(tween(Motion.IN_MS + 60, delayMillis = FADE_THROUGH_MS), initialScale = 0.97f)
                            },
                            exitTransition = { if (PageMove.switching) ExitTransition.None else fadeOut(tween(FADE_THROUGH_MS + 30)) },
                            popEnterTransition = { if (PageMove.switching) EnterTransition.None else fadeIn(tween(Motion.IN_MS, delayMillis = FADE_THROUGH_MS)) },
                            popExitTransition = { if (PageMove.switching) ExitTransition.None else fadeOut(tween(FADE_THROUGH_MS + 30)) },
                        ) {
                            composable(Routes.LOGIN) {
                                LoginScreen(onDone = {
                                    nav.navigate(Routes.MAIN) { popUpTo(nav.graph.id) { inclusive = true } }
                                })
                            }
                            if (Perf.on) composable(Routes.PERFORMANCE) { PerfScreen() }
                            composable(Routes.MAIN) {
                                MainScreen(
                                    openDetails = openTitle,
                                    // Continue watching: show page underneath, so Back returns to it. Resumes silently.
                                    playViaDetails = { detailsId, videoId ->
                                        PageMove.openedPlainly(detailsId)
                                        nav.navigate(Routes.details(detailsId))
                                        nav.navigate(Routes.player(videoId, Start.RESUME))
                                    },
                                    openGroup = { id, title -> nav.navigate(Routes.group(id, title)) },
                                    signIn = { nav.navigate(Routes.LOGIN) },
                                    signedOut = {
                                        nav.navigate(Routes.LOGIN) { popUpTo(Routes.MAIN) { inclusive = true } }
                                    },
                                )
                            }
                            composable(
                                "details/{id}?last={last}&play={play}",
                                arguments = listOf(
                                    navArgument("id") { type = NavType.StringType },
                                    navArgument("last") { type = NavType.StringType; nullable = true; defaultValue = null },
                                    navArgument("play") { type = NavType.StringType; nullable = true; defaultValue = null },
                                ),
                            ) { e ->
                                DetailsScreen(
                                    id = e.arguments?.getString("id").orEmpty(),
                                    lastHint = e.arguments?.getString("last"),
                                    autoPlay = e.arguments?.getString("play") == "1",
                                    play = { id, start -> nav.navigate(Routes.player(id, start)) },
                                    openDetails = openTitlePlain,
                                    openPerson = openPerson,
                                    openTrailer = { trailer, title, picture -> nav.navigate(Routes.trailer(trailer, title, picture)) },
                                    back = { nav.popBackStack() },
                                )
                            }
                            composable(
                                "trailer?file={file}&yt={yt}&title={title}&pic={pic}",
                                arguments = listOf(
                                    navArgument("file") { type = NavType.StringType; nullable = true; defaultValue = null },
                                    navArgument("yt") { type = NavType.StringType; nullable = true; defaultValue = null },
                                    navArgument("title") { type = NavType.StringType; nullable = true; defaultValue = null },
                                    navArgument("pic") { type = NavType.StringType; nullable = true; defaultValue = null },
                                ),
                            ) { e ->
                                // left-to-right like the player (◀ = back in time)
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    TrailerScreen(
                                        file = e.arguments?.getString("file")?.takeIf { it.isNotBlank() },
                                        youtube = e.arguments?.getString("yt").orEmpty().split(',').filter { it.isNotBlank() },
                                        title = e.arguments?.getString("title").orEmpty().trim(),
                                        picture = e.arguments?.getString("pic")?.takeIf { it.startsWith("http") },
                                        exit = { nav.popBackStack() },
                                    )
                                }
                            }
                            composable(
                                "group/{id}/{title}",
                                arguments = listOf(
                                    navArgument("id") { type = NavType.StringType },
                                    navArgument("title") { type = NavType.StringType },
                                ),
                            ) { e ->
                                GroupGridScreen(
                                    groupId = e.arguments?.getString("id").orEmpty(),
                                    title = Uri.decode(e.arguments?.getString("title").orEmpty()).trim(),
                                    openDetails = openTitlePlain,
                                )
                            }
                            composable(
                                "person/{id}/{name}?photos={photos}",
                                arguments = listOf(
                                    navArgument("id") { type = NavType.StringType },
                                    navArgument("name") { type = NavType.StringType },
                                    navArgument("photos") { type = NavType.StringType; nullable = true; defaultValue = null },
                                ),
                            ) { e ->
                                PersonScreen(
                                    personId = e.arguments?.getString("id").orEmpty(),
                                    name = Uri.decode(e.arguments?.getString("name").orEmpty()).trim(),
                                    openDetails = openTitlePlain,
                                    photos = Routes.photosFrom(e.arguments?.getString("photos")),
                                )
                            }
                            composable(
                                "player/{id}/{start}",
                                arguments = listOf(
                                    navArgument("id") { type = NavType.StringType },
                                    navArgument("start") { type = NavType.LongType },
                                ),
                            ) { e ->
                                // The player keeps a left-to-right timeline even in Arabic (◀ = back in time).
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    PlayerScreen(
                                        videoId = e.arguments?.getString("id").orEmpty(),
                                        startMs = e.arguments?.getLong("start") ?: Start.RESUME,
                                        exit = { nav.popBackStack() },
                                        home = toHome,
                                        onAsleep = { asleep = it },
                                    )
                                }
                            }
                        }
                        // A card picked in the TV's own Continue watching row: the title's page, then playing on
                        // from where it was left (Back returns to the page, then Home).
                        LaunchedEffect(link) {
                            val l = link ?: return@LaunchedEffect
                            link = null
                            nav.popBackStack(Routes.MAIN, inclusive = false)
                            nav.navigate(Routes.details(l.detailsId))
                            nav.navigate(Routes.player(l.videoId, Start.RESUME))
                        }
                        // the staged move's curtain and the logo it carries, above the pages
                        PageMove.Layer()
                        UpdatePrompt()
                        CrashNotice()
                        // quick options (☰ / hold OK) and confirmations, above every screen
                        OverlayHost()
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        UiSession.closed(this)
        remaking = isChangingConfigurations
        if (PageMove.backKey === goBack) PageMove.backKey = null
        com.cinematv.app.ui.components.AppNav.release(this)
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(PLAYING, Reopening.plays(pageNow()))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        WatchNext.linkFrom(intent)?.let { link = it }
    }

    private var leftBefore = false

    private companion object {
        /** A window closing only to be made again at once (a change of the TV's settings): what its pages had goes on. */
        var remaking = false
    }

    override fun onStart() {
        super.onStart()
        if (Perf.on) Perf.visible(this, true, again = leftBefore)
        com.cinematv.app.ui.components.Quiet.hidden = false
        // in front again (a second window of the app, opened over this one, closed): the window-level hooks are this
        // one's again (until 1.65 the closed one had taken them back, and Back during a page's opening was lost)
        PageMove.backKey = goBack
        openDetails?.let { com.cinematv.app.ui.components.AppNav.use(this, openPage, it) }
    }

    /**
     * The app is left: the TV's own Continue watching row catches up, what the app learnt is saved now (it
     * may be closed while away), and background work waits until it's back.
     */
    override fun onStop() {
        super.onStop()
        // (the player has paused and saved its place by now)
        if (asleep) { asleep = false; toHome() }
        leftBefore = true
        if (Perf.on) Perf.visible(this, false, again = false)
        com.cinematv.app.ui.components.Quiet.hidden = true
        WatchNext.sync(application as CinemaApp)
        runCatching { (application as CinemaApp).repo.backdrops.saveNow() }
        // the app may be closed in the background: anything of the accounts' own not written yet goes now (in the
        // background; a write that failed is tried again here)
        (application as CinemaApp).let { app -> app.appScope.launch { attempt { app.stores.accounts.flush() } } }
    }
}
