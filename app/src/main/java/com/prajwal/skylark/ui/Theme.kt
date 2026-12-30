package com.prajwal.skylark.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.prajwal.skylark.R
import com.prajwal.skylark.data.Topic

/** Newsreader carries what was written; Schibsted Grotesk carries everything the app itself says. */
private val serif = FontFamily(Font(R.font.newsreader_regular), Font(R.font.newsreader_medium, FontWeight.Medium))
private val sans = FontFamily(Font(R.font.schibsted_regular), Font(R.font.schibsted_semibold, FontWeight.SemiBold), Font(R.font.schibsted_bold, FontWeight.Bold))

private fun style(family: FontFamily, size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = family, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight)

private val type = Typography(
    displaySmall = style(serif, 34, 39, FontWeight.Medium),
    headlineLarge = style(sans, 35, 41, FontWeight.Bold),
    headlineMedium = style(serif, 27, 33, FontWeight.Medium),
    headlineSmall = style(serif, 22, 27, FontWeight.Medium),
    titleLarge = style(sans, 22, 28, FontWeight.Bold),
    titleMedium = style(sans, 16, 22, FontWeight.SemiBold),
    titleSmall = style(sans, 14, 19, FontWeight.SemiBold),
    bodyLarge = style(sans, 16, 23),
    bodyMedium = style(sans, 15, 21),
    bodySmall = style(sans, 13, 18),
    labelLarge = style(sans, 14, 20, FontWeight.SemiBold),
    labelMedium = style(sans, 12, 16, FontWeight.SemiBold),
    labelSmall = style(sans, 11, 14, FontWeight.SemiBold),
)

private val light = lightColorScheme(
    primary = Color(0xFFA9500F), onPrimary = Color.White, primaryContainer = Color(0xFFFBE4CC), onPrimaryContainer = Color(0xFF5A2A06),
    secondary = Color(0xFF1E3A5F), onSecondary = Color.White, secondaryContainer = Color(0xFFE4EAF2), onSecondaryContainer = Color(0xFF1E3A5F),
    background = Color(0xFFF7F8FA), onBackground = Color(0xFF12161C), surface = Color(0xFFF7F8FA), onSurface = Color(0xFF12161C),
    surfaceVariant = Color(0xFFE9EDF2), onSurfaceVariant = Color(0xFF56606D), outline = Color(0xFF8A94A1), outlineVariant = Color(0xFFE0E4EA),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White, surfaceContainer = Color.White, surfaceContainerHigh = Color(0xFFEFF2F6), surfaceContainerHighest = Color(0xFFE9EDF2),
    error = Color(0xFFB3261E),
)
private val dark = darkColorScheme(
    primary = Color(0xFFF2B45F), onPrimary = Color(0xFF3B2204), primaryContainer = Color(0xFF4A2F0E), onPrimaryContainer = Color(0xFFFBE0BA),
    secondary = Color(0xFFA9C4E4), onSecondary = Color(0xFF10233A), secondaryContainer = Color(0xFF22303F), onSecondaryContainer = Color(0xFFD5E3F3),
    background = Color(0xFF0F1318), onBackground = Color(0xFFE9EDF2), surface = Color(0xFF0F1318), onSurface = Color(0xFFE9EDF2),
    surfaceVariant = Color(0xFF232A33), onSurfaceVariant = Color(0xFF9DA8B5), outline = Color(0xFF6C7784), outlineVariant = Color(0xFF252C35),
    surfaceContainerLowest = Color(0xFF0B0E12), surfaceContainerLow = Color(0xFF151A20), surfaceContainer = Color(0xFF171C23), surfaceContainerHigh = Color(0xFF1E242C), surfaceContainerHighest = Color(0xFF262D36),
    error = Color(0xFFFFB4AB),
)

internal val LocalDark = staticCompositionLocalOf { false }

val Topic.tint: Color
    @Composable get() = when (this) {
        Topic.SHORTS -> if (LocalDark.current) Color(0xFFF59C8C) else Color(0xFFB23A28)
        Topic.TECH -> if (LocalDark.current) Color(0xFF8DB4F5) else Color(0xFF2559B0)
        Topic.MARKETS -> if (LocalDark.current) Color(0xFF7CCBA4) else Color(0xFF1B6E4C)
        Topic.LEARN -> if (LocalDark.current) Color(0xFFE3D27A) else Color(0xFF6B5A08)
        Topic.ART -> if (LocalDark.current) Color(0xFFEFA0C5) else Color(0xFF9C2F67)
        Topic.MUSIC -> if (LocalDark.current) Color(0xFFBFA6F5) else Color(0xFF6440B5)
        Topic.ADVENTURE -> if (LocalDark.current) Color(0xFFE9B07A) else Color(0xFF8F4A12)
        Topic.FILM -> if (LocalDark.current) Color(0xFF93C6CF) else Color(0xFF2C6470)
    }

@Composable
fun SkylarkTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalDark provides darkTheme) {
        MaterialTheme(colorScheme = if (darkTheme) dark else light, typography = type, content = content)
    }
