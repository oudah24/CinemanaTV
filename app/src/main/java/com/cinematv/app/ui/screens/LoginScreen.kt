package com.cinematv.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cinematv.app.ui.components.TvButton
import com.cinematv.app.ui.theme.C

@Composable
fun tvTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Color.White, unfocusedTextColor = C.Text,
    focusedBorderColor = Color.White, unfocusedBorderColor = C.TextFaint,
    focusedLabelColor = Color.White, unfocusedLabelColor = C.TextDim,
    cursorColor = C.Accent, focusedContainerColor = C.SurfaceHi, unfocusedContainerColor = C.Surface,
)

@Composable
fun LoginScreen(onDone: () -> Unit) {
    val vm: LoginViewModel = viewModel()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    val userFocus = remember { FocusRequester() }
    val passFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { userFocus.requestFocus() } }

    Box(
        Modifier.fillMaxSize().background(
            Brush.radialGradient(listOf(Color(0xFF3A0A0E), C.Bg), radius = 1400f)
        ),
        contentAlignment = Alignment.Center,
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 80.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("CINEMANA", color = C.Accent, fontSize = 52.sp, fontWeight = FontWeight.Black, letterSpacing = 4.sp)
                Text("for Android TV", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(18.dp))
                Text(
                    "Sign in with your Shabakaty account to sync your watch history, My List and favourites with the Cinemana website and phone app.",
                    style = MaterialTheme.typography.bodyLarge, modifier = Modifier.widthIn(max = 460.dp)
                )
            }
            Column(
                Modifier.width(420.dp).background(C.Surface.copy(alpha = 0.85f), RoundedCornerShape(18.dp)).padding(32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text("Sign in", style = MaterialTheme.typography.headlineSmall)
                OutlinedTextField(
                    value = user, onValueChange = { user = it }, singleLine = true,
                    label = { Text("Username or email") }, colors = tvTextFieldColors(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { runCatching { passFocus.requestFocus() } }),
                    modifier = Modifier.fillMaxWidth().focusRequester(userFocus),
                )
                OutlinedTextField(
                    value = pass, onValueChange = { pass = it }, singleLine = true,
                    label = { Text("Password") }, colors = tvTextFieldColors(),
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { vm.login(user, pass, onDone) }),
                    modifier = Modifier.fillMaxWidth().focusRequester(passFocus),
                )
                error?.let { Text(it, color = Color(0xFFFF6B6B), style = MaterialTheme.typography.bodyMedium) }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    TvButton(if (busy) "Signing in…" else "Sign in", Icons.AutoMirrored.Filled.Login, primary = true) {
                        if (!busy) vm.login(user, pass, onDone)
                    }
                    TvButton("Skip for now", onClick = onDone)
                }
            }
        }
    }
}
