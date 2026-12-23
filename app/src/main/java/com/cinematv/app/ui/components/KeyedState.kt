package com.cinematv.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember

/**
 * A value worked out in the background, as Compose's `produceState`, except that it starts again from [initial]
 * whenever one of [keys] changes. (`produceState` keeps the value it had for the old keys: a producer that only
 * looks up what isn't known yet then went on showing the previous title's light, pictures or story for the next
 * one. Home's room kept its first title's colour for every title this way, until 1.58.)
 */
@Composable
fun <T> produceKeyedState(initial: T, vararg keys: Any?, producer: suspend MutableState<T>.() -> Unit): State<T> {
    val state = remember(*keys) { mutableStateOf(initial) }
    LaunchedEffect(*keys) { state.producer() }
    return state
}
