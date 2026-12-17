@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.cinematv.app.ui.components

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import com.cinematv.app.CinemaApp
import com.cinematv.app.ui.theme.Motion

/**
 * Home → a title's page as one move (and back): Home's top and the title page's top show the same picture and
 * logo, so opening a title from Home keeps them on screen and glides them to their places on the page while
 * the rest fades. The pages are given the shared scope (MainActivity) and their own page scope.
 */
val LocalSharedScope = staticCompositionLocalOf<SharedTransitionScope?> { null }
val LocalPageScope = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

/** A TV short of memory keeps the plain fade. */
object SharedMotion {
    val on: Boolean get() = !CinemaApp.instance.lowMemory
}

/**
 * A piece of the page that moves to (or from) the same piece on the next page: [key] names it on both
 * ("logo:<show id>"). [bounds]: its place and size move while its look cross-fades (pictures that change);
 * else it's taken as the same thing (a logo).
 */
@Composable
fun Modifier.sharedPiece(key: String, bounds: Boolean = false): Modifier {
    val shared = LocalSharedScope.current ?: return this
    val page = LocalPageScope.current ?: return this
    if (!SharedMotion.on) return this
    return with(shared) {
        val state = rememberSharedContentState(key)
        val pace = BoundsTransform { _, _ -> tween(Motion.IN_MS) }
        if (bounds) this@sharedPiece.sharedBounds(state, page, boundsTransform = pace)
        else this@sharedPiece.sharedElement(state, page, boundsTransform = pace)
    }
}
