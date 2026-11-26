package com.cinematv.app

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.cinematv.app.player.PlayerScreen
import com.cinematv.app.ui.screens.DetailsScreen
import com.cinematv.app.ui.screens.GroupGridScreen
import com.cinematv.app.ui.screens.LoginScreen
import com.cinematv.app.ui.screens.MainScreen
import com.cinematv.app.ui.theme.C
import com.cinematv.app.ui.theme.CinemaTheme

object Routes {
    const val LOGIN = "login"
    const val MAIN = "main"
    fun details(id: String) = "details/$id"
    /** start = -1 → resume from saved position, 0 → from the beginning. */
    fun player(id: String, start: Long = -1) = "player/$id/$start"
    fun group(id: String, title: String) = "group/$id/${Uri.encode(title.ifBlank { " " })}"
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as CinemaApp
        setContent {
            CinemaTheme {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(C.Bg)
                        // One press of Back always means "back" (the toolkit otherwise spends the first
                        // press just clearing the highlight on TV remotes).
                        .onPreviewKeyEvent { e ->
                            if (e.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
                                if (e.type == KeyEventType.KeyUp) onBackPressedDispatcher.onBackPressed()
                                true
                            } else false
                        }
                ) {
                    val nav = rememberNavController()
                    NavHost(nav, startDestination = if (app.auth.isLoggedIn) Routes.MAIN else Routes.LOGIN) {
                        composable(Routes.LOGIN) {
                            LoginScreen(onDone = {
                                nav.navigate(Routes.MAIN) { popUpTo(nav.graph.id) { inclusive = true } }
                            })
                        }
                        composable(Routes.MAIN) {
                            MainScreen(
                                openDetails = { nav.navigate(Routes.details(it)) },
                                play = { id, start -> nav.navigate(Routes.player(id, start)) },
                                playViaDetails = { detailsId, videoId ->
                                    nav.navigate(Routes.details(detailsId))
                                    nav.navigate(Routes.player(videoId))
                                },
                                openGroup = { id, title -> nav.navigate(Routes.group(id, title)) },
                                signIn = { nav.navigate(Routes.LOGIN) },
                                signedOut = {
                                    nav.navigate(Routes.LOGIN) { popUpTo(Routes.MAIN) { inclusive = true } }
                                },
                            )
                        }
                        composable(
                            "details/{id}",
                            arguments = listOf(navArgument("id") { type = NavType.StringType }),
                        ) { e ->
                            DetailsScreen(
                                id = e.arguments?.getString("id").orEmpty(),
                                play = { id, start -> nav.navigate(Routes.player(id, start)) },
                                openDetails = { nav.navigate(Routes.details(it)) },
                                back = { nav.popBackStack() },
                            )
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
                                openDetails = { nav.navigate(Routes.details(it)) },
                            )
                        }
                        composable(
                            "player/{id}/{start}",
                            arguments = listOf(
                                navArgument("id") { type = NavType.StringType },
                                navArgument("start") { type = NavType.LongType },
                            ),
                        ) { e ->
                            PlayerScreen(
                                videoId = e.arguments?.getString("id").orEmpty(),
                                startMs = e.arguments?.getLong("start") ?: -1L,
                                exit = { nav.popBackStack() },
                            )
                        }
                    }
                }
            }
        }
    }
}
