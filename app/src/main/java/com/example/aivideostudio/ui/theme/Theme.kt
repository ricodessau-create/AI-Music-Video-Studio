package com.example.aivideostudio.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object Andromeda {
    val Night = Color(0xFF080B18)
    val Panel = Color(0xFF101528)
    val PanelLight = Color(0xFF151D35)
    val Line = Color(0xFF26304F)
    val Text = Color(0xFFF4F6FF)
    val Muted = Color(0xFFA9B2CF)
    val Violet = Color(0xFFA855F7)
    val Blue = Color(0xFF39A9FF)
    val Cyan = Color(0xFF45E1FF)
    val Success = Color(0xFF4ADE9C)
    val Warning = Color(0xFFFFC861)
    val Error = Color(0xFFFF7A90)

    val Action = Brush.horizontalGradient(listOf(Color(0xFF7548D9), Color(0xFF2F6FD6)))
    val Backdrop = Brush.verticalGradient(
        0f to Color(0xFF1A1440),
        0.35f to Night,
        1f to Night
    )
}

private val colors = darkColorScheme(
    primary = Andromeda.Blue,
    onPrimary = Andromeda.Night,
    primaryContainer = Color(0xFF23315F),
    onPrimaryContainer = Andromeda.Text,
    secondary = Andromeda.Violet,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF2B2157),
    onSecondaryContainer = Andromeda.Text,
    tertiary = Andromeda.Cyan,
    background = Andromeda.Night,
    onBackground = Andromeda.Text,
    surface = Andromeda.Panel,
    onSurface = Andromeda.Text,
    surfaceVariant = Andromeda.PanelLight,
    onSurfaceVariant = Andromeda.Muted,
    outline = Andromeda.Line,
    outlineVariant = Andromeda.Line,
    error = Andromeda.Error
)

private val base = Typography()
private val typography = base.copy(
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold, fontSize = 30.sp),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Bold),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold)
)

@Composable
fun StudioTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = colors,
        typography = typography,
        shapes = Shapes(
            small = RoundedCornerShape(10.dp),
            medium = RoundedCornerShape(18.dp),
            large = RoundedCornerShape(24.dp)
        ),
        content = content
    )
}
