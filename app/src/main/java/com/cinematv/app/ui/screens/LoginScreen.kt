package com.cinematv.app.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cinematv.app.ui.components.Chip
import com.cinematv.app.ui.components.TvButton
import com.cinematv.app.ui.theme.C
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

@Composable
fun tvTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Color.White, unfocusedTextColor = C.Text,
    focusedBorderColor = Color.White, unfocusedBorderColor = C.TextFaint,
    focusedLabelColor = Color.White, unfocusedLabelColor = C.TextDim,
    cursorColor = C.Accent, focusedContainerColor = C.SurfaceHi, unfocusedContainerColor = C.Surface,
)

/** QR containing just the numeric code – the Cinemana phone app's scanner expects exactly that. */
private fun qrBitmap(text: String, size: Int = 480): ImageBitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
    val px = IntArray(size * size)
    for (y in 0 until size) for (x in 0 until size) px[y * size + x] = if (m.get(x, y)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    bmp.setPixels(px, 0, size, 0, 0, size, size)
    return bmp.asImageBitmap()
}

@Composable
fun LoginScreen(onDone: () -> Unit) {
    val vm: LoginViewModel = viewModel()
    var mode by remember { mutableStateOf("password") }

    Box(
        Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFF3A0A0E), C.Bg), radius = 1400f)),
        contentAlignment = Alignment.Center,
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 64.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 32.dp)) {
                Text("CINEMANA", color = C.Accent, fontSize = 40.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp, maxLines = 1, softWrap = false)
                Text("for Android TV", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(18.dp))
                Text(
                    "Sign in to sync your watch history, My List and favourites with the Cinemana website and phone app.\n\n" +
                        "Signed up with Google? Use \"Phone / Google\" – you approve the TV from the Cinemana phone app.",
                    style = MaterialTheme.typography.bodyLarge, modifier = Modifier.widthIn(max = 460.dp)
                )
                Spacer(Modifier.height(24.dp))
                TvButton("Skip for now", onClick = onDone)
            }
            Column(
                Modifier.width(460.dp).background(C.Surface.copy(alpha = 0.88f), RoundedCornerShape(18.dp)).padding(28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Chip("Email & password", mode == "password") { mode = "password"; vm.stopDevice() }
                    Chip("Phone / Google", mode == "device") {
                        if (mode != "device") { mode = "device"; vm.startDevice(onDone) }
                    }
                }
                if (mode == "password") PasswordForm(vm, onDone) else DevicePanel(vm, onDone) { mode = "password"; vm.stopDevice() }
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
        label = { Text("Username or email") }, colors = tvTextFieldColors(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
        keyboardActions = KeyboardActions(onNext = { runCatching { passFocus.requestFocus() } }),
        modifier = Modifier.fillMaxWidth(),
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
    TvButton(if (busy) "Signing in…" else "Sign in", Icons.AutoMirrored.Filled.Login, primary = true) {
        if (!busy) vm.login(user, pass, onDone)
    }
}

@Composable
private fun DevicePanel(vm: LoginViewModel, onDone: () -> Unit, usePassword: () -> Unit) {
    val state by vm.device.collectAsStateWithLifecycle()
    when (val s = state) {
        DeviceUi.Idle, DeviceUi.Starting -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(color = C.Accent, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(14.dp))
            Text("Getting a sign-in code…", style = MaterialTheme.typography.bodyLarge)
        }
        is DeviceUi.Code -> {
            val qr = remember(s.code) { runCatching { qrBitmap(s.code) }.getOrNull() }
            Row(verticalAlignment = Alignment.CenterVertically) {
                qr?.let {
                    Image(it, "QR code", Modifier.size(170.dp).background(Color.White, RoundedCornerShape(8.dp)).padding(6.dp))
                    Spacer(Modifier.width(20.dp))
                }
                Column {
                    Text("Your code", style = MaterialTheme.typography.labelMedium)
                    Text(s.code, color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
                }
            }
            Text(
                "1. Open the Cinemana app on your phone (signed in with your Google account).\n" +
                    "2. Find \"QR Login\" (تسجيل دخول بـ QR) in the app.\n" +
                    "3. Scan this QR code, or type the number. The TV signs in automatically.",
                style = MaterialTheme.typography.bodyMedium,
            )
            s.message?.let {
                Text(it, color = Color(0xFFFF6B6B), style = MaterialTheme.typography.bodyMedium)
                TvButton("Get a new code", Icons.Default.Refresh, primary = true) { vm.startDevice(onDone) }
            }
        }
        is DeviceUi.Unavailable -> {
            Text(s.message, color = Color(0xFFFF6B6B), style = MaterialTheme.typography.bodyLarge)
            if (s.unsupported) Text(
                "You can still sign in with a Google-created account by giving it a password:\n" +
                    "1. On your phone or PC, open account.shabakaty.cc and choose \"Forgot password\".\n" +
                    "2. Enter your Gmail address and follow the email to set a password.\n" +
                    "3. Come back here and sign in with that email and password.\n" +
                    "Google sign-in keeps working on the website and phone app as before.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvButton("Try again", Icons.Default.QrCode2) { vm.startDevice(onDone) }
                TvButton("Use email & password", primary = true, onClick = usePassword)
            }
        }
    }
}
