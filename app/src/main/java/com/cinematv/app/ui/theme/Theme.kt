package com.cinematv.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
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

/**
 * Design tokens shared by every screen (and the player): spacing, three corner sizes, and the
 * text styles for cards. Sizes are chosen to be read comfortably from the sofa.
 */
object Ui {
    // TV safe area: Fire TV / Android TV ask to keep everything out of the outer 5% (48 x 27 dp).
    val Edge = 48.dp          // side margin of every page, row, grid and the player
    val EdgeTop = 32.dp       // where page titles start
    val EdgeBottom = 28.dp    // nothing lower than this (player buttons, last rows)
    val Gap = 18.dp           // between cards
    val RowGap = 24.dp        // between rows of posters in grids
    val RowSpace = 18.dp      // below each row of cards (Home, show page, person page)
    val Poster = 150.dp       // poster card width everywhere (Home rows, grids, search)
    val Wide = 260.dp         // wide card width
    val RadiusS = 8.dp        // badges, small chips
    val RadiusM = 12.dp       // cards, rows, buttons in lists
    val RadiusL = 18.dp       // dialogs, panels
    val ShapeS = RoundedCornerShape(RadiusS)
    val ShapeM = RoundedCornerShape(RadiusM)
    val ShapeL = RoundedCornerShape(RadiusL)
    val Pill = RoundedCornerShape(50)
    val PanelBg = Color(0xF7121218)
    val Scrim = Color(0xB3000000)
}

object Txt {
    val cardTitle = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = C.Text, lineHeight = 19.sp)
    val cardMeta = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, color = C.TextDim, lineHeight = 17.sp)
    val badge = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold, lineHeight = 15.sp)
}

private val typography = Typography(
    displaySmall = TextStyle(fontSize = 40.sp, fontWeight = FontWeight.Black, color = C.Text, lineHeight = 46.sp),
    headlineSmall = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, color = C.Text),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = C.Text),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = C.Text),
    bodyLarge = TextStyle(fontSize = 17.sp, color = C.TextDim, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 15.sp, color = C.TextDim, lineHeight = 21.sp),
    labelLarge = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, color = C.TextDim),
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
