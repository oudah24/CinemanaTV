package com.cinematv.app.ui.screens

import com.cinematv.app.ui.t
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.filled.Smartphone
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
import com.cinematv.app.ui.components.PhoneEvent
import com.cinematv.app.ui.components.PhoneKind
import com.cinematv.app.ui.components.PhoneRequest
import com.cinematv.app.ui.components.PhoneTyping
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

    Box(
        Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFF3A0A0E), C.Bg), radius = 1400f)),
        contentAlignment = Alignment.Center,
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 64.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 32.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        androidx.compose.ui.res.painterResource(com.cinematv.app.R.mipmap.ic_launcher), "Cinemana",
                        Modifier.size(76.dp),
                    )
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text("CINEMANA", color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp, maxLines = 1, softWrap = false)
                        Text(t("for Android TV"), style = MaterialTheme.typography.titleLarge.copy(color = C.TextDim))
                    }
                }
                Spacer(Modifier.height(18.dp))
                Text(
                    t("Sign in with your Shabakaty account."),
                    style = MaterialTheme.typography.bodyLarge, modifier = Modifier.widthIn(max = 460.dp)
                )
                Spacer(Modifier.height(24.dp))
                TvButton(t("Skip for now"), onClick = onDone)
            }
            Column(
                Modifier.width(460.dp).background(com.cinematv.app.ui.theme.Ui.PanelBg, com.cinematv.app.ui.theme.Ui.ShapeL).padding(28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(t("Sign in"), style = MaterialTheme.typography.headlineSmall)
                PasswordForm(vm, onDone)
            }
        }
    }
}

@Composable
private fun PasswordForm(vm: LoginViewModel, onDone: () -> Unit) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    val passFocus = remember { FocusRequester() }

    OutlinedTextField(
        value = user, onValueChange = { user = it }, singleLine = true,
        label = { Text(t("Username")) }, colors = tvTextFieldColors(), shape = com.cinematv.app.ui.theme.Ui.ShapeM,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
        keyboardActions = KeyboardActions(onNext = { runCatching { passFocus.requestFocus() } }),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = pass, onValueChange = { pass = it }, singleLine = true,
        label = { Text(t("Password")) }, colors = tvTextFieldColors(), shape = com.cinematv.app.ui.theme.Ui.ShapeM,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { vm.login(user, pass, onDone) }),
        modifier = Modifier.fillMaxWidth().focusRequester(passFocus),
    )
    error?.let { Text(it, color = C.Error, style = MaterialTheme.typography.bodyMedium) }
    TvButton(if (busy) t("Signing in…") else t("Sign in"), Icons.AutoMirrored.Filled.Login, primary = true) {
        if (!busy) vm.login(user, pass, onDone)
    }
    // typing a password with the remote is slow: the phone's keyboard instead (a QR code to scan)
    val phoneButton = remember { FocusRequester() }
    TvButton(t("Sign in with your phone"), Icons.Default.Smartphone, Modifier.focusRequester(phoneButton)) {
        PhoneTyping.open(PhoneRequest(PhoneKind.SIGN_IN, returnTo = phoneButton, onEvent = { e ->
            if (e is PhoneEvent.SignIn) {
                user = e.user; pass = e.pass
                PhoneTyping.status = t("Signing in…")
                vm.login(e.user, e.pass, onDone = { PhoneTyping.close(); onDone() }) { ok, message ->
                    e.reply(ok, message)
                    if (!ok) PhoneTyping.status = message
                }
            }
        }))
    }
}
