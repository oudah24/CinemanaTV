package com.cinematv.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object C {
    val Bg = Color(0xFF0B0B0F)
    val Surface = Color(0xFF16161D)
    val SurfaceHi = Color(0xFF22222C)
    val Accent = Color(0xFFE50914)
    val Text = Color(0xFFF5F5F7)
    val TextDim = Color(0xFFA7A7B3)
    val TextFaint = Color(0xFF6E6E7A)
    val Focus = Color(0xFFFFFFFF)
    val Gold = Color(0xFFF5C518)
}

private val typography = Typography(
    displaySmall = TextStyle(fontSize = 40.sp, fontWeight = FontWeight.Black, color = C.Text, lineHeight = 46.sp),
    headlineSmall = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, color = C.Text),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = C.Text),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = C.Text),
    bodyLarge = TextStyle(fontSize = 16.sp, color = C.TextDim, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, color = C.TextDim, lineHeight = 20.sp),
    labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = C.TextDim),
)

@Composable
fun CinemaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = C.Accent, onPrimary = Color.White,
            background = C.Bg, onBackground = C.Text,
            surface = C.Surface, onSurface = C.Text,
            surfaceVariant = C.SurfaceHi, onSurfaceVariant = C.TextDim,
        ),
        typography = typography,
        content = content,
    )
}
