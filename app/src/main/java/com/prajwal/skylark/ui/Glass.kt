package com.prajwal.skylark.ui

import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow

/** The page that floating glass looks through. */
val LocalPane = staticCompositionLocalOf<Backdrop?> { null }

/**
 * Glass that floats over moving content, for the bar, menus and messages: it blurs what passes underneath and bends it
 * at the edges. Thick glass is for anything with more than a word or two on it.
 */
@Composable
fun Modifier.glass(shape: CornerBasedShape = CircleShape, thick: Boolean = false): Modifier {
    val dark = LocalDark.current
    val pane = LocalPane.current
    // Phones before Android 12 can't blur, so there the glass is nearly opaque.
    if (pane == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S)
        return shadow(10.dp, shape).background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .96f), shape).border(.8.dp, edge(dark), shape)
    val fill = when {
        dark -> Color(0xFF10151B).copy(alpha = if (thick) .66f else .42f)
        else -> Color.White.copy(alpha = if (thick) .72f else .50f)
    }
    return drawBackdrop(
        backdrop = pane,
        shape = { shape },
        effects = {
            vibrancy()
            blur((if (thick) 18.dp else 7.dp).toPx())
            lens(16.dp.toPx(), 32.dp.toPx())
        },
        highlight = { Highlight.Default.copy(alpha = if (dark) .7f else 1f) },
        shadow = { Shadow(radius = 24.dp, color = Color.Black.copy(alpha = if (dark) .34f else .13f)) },
        onDrawSurface = { drawRect(fill) },
    )
}

/** A lighter frosting for controls that sit on a post itself, where the page behind is already a soft wash of colour. */
@Composable
fun Modifier.frost(shape: Shape = CircleShape): Modifier {
    val dark = LocalDark.current
    return clip(shape).background(if (dark) Color.White.copy(alpha = .12f) else Color.White.copy(alpha = .55f)).border(.8.dp, edge(dark), shape)
}

/** Light catches the top edge of the glass. */
private fun edge(dark: Boolean) = Brush.verticalGradient(
    if (dark) listOf(Color.White.copy(alpha = .36f), Color.White.copy(alpha = .07f)) else listOf(Color.White, Color.White.copy(alpha = .35f)),
)

/** Gives slightly under the finger instead of showing a ripple. */
fun Modifier.press(label: String? = null, role: Role? = Role.Button, enabled: Boolean = true, onClick: () -> Unit): Modifier = composed {
    val touches = remember { MutableInteractionSource() }
    val down by touches.collectIsPressedAsState()
    val scale by animateFloatAsState(if (down) .93f else 1f, spring(dampingRatio = .55f, stiffness = 700f), label = "press")
    graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(touches, null, enabled, label, role, onClick)
}

/** A round button on a post. */
@Composable
fun FrostButton(@DrawableRes icon: Int, label: String, modifier: Modifier = Modifier, size: Dp = 48.dp, tint: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) =
    Box(modifier.size(size).press(onClick = onClick).frost(), contentAlignment = Alignment.Center) { Icon(painterResource(icon), label, Modifier.size(size * .5f), tint = tint) }

/** A round button that floats over the page. */
@Composable
fun GlassButton(@DrawableRes icon: Int, label: String, modifier: Modifier = Modifier, size: Dp = 48.dp, tint: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) =
    Box(modifier.size(size).press(onClick = onClick).glass(), contentAlignment = Alignment.Center) { Icon(painterResource(icon), label, Modifier.size(size * .42f), tint = tint) }
