package com.prajwal.skylark.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.transformations
import coil3.size.Size
import coil3.transform.Transformation
import com.prajwal.skylark.data.Topic
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

/**
 * The page behind a post: its own picture melted into soft colour, or a wash of the topic's colour where there is no
 * picture. Darkest, or in light mode palest, at the bottom, where the words are.
 */
@Composable
fun Haze(image: String?, topic: Topic, modifier: Modifier = Modifier) = Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
    val ground = MaterialTheme.colorScheme.background
    val tint = topic.tint
    val dark = LocalDark.current
    if (image == null) Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(tint.copy(alpha = .42f), tint.copy(alpha = .16f), tint.copy(alpha = .30f)))))
    else {
        val context = LocalContext.current
        val shown = remember(image) { Animatable(0f) }
        val scope = rememberCoroutineScope()
        AsyncImage(
            remember(image, dark) { ImageRequest.Builder(context).data(image).size(Size(160, 160)).allowHardware(false).transformations(Melt(dark)).build() }, null,
            Modifier.fillMaxSize().graphicsLayer { alpha = shown.value }, contentScale = ContentScale.Crop,
            onSuccess = { scope.launch { shown.animateTo(1f, tween(280)) } },
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to ground.copy(alpha = .58f), .45f to ground.copy(alpha = .50f), .74f to ground.copy(alpha = .84f), 1f to ground.copy(alpha = .95f))))
    }
}

/**
 * Shrinks a picture to a few dozen pixels and smooths it. Drawn at full size it looks like a heavy blur, on every
 * version of Android and at almost no cost. Glaring colours are calmed in the dark, and murky ones lifted in the light.
 */
class Melt(private val dark: Boolean) : Transformation() {
    override val cacheKey = "melt-2-$dark"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val scale = 44f / max(1, min(input.width, input.height))
        val w = max(1, (input.width * scale).toInt()).coerceAtMost(120)
        val h = max(1, (input.height * scale).toInt()).coerceAtMost(120)
        val small = Bitmap.createScaledBitmap(input, w, h, true).copy(Bitmap.Config.ARGB_8888, true)
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        repeat(3) { smooth(px, w, h, 5) }
        for (i in px.indices) px[i] = enrich(px[i])
        small.setPixels(px, 0, w, 0, 0, w, h)
        return small
    }

    /** One pass of a box blur each way. Three of them are close to a true blur. */
    private fun smooth(px: IntArray, w: Int, h: Int, radius: Int) {
        val line = IntArray(max(w, h))
        fun run(start: Int, step: Int, n: Int) {
            for (i in 0 until n) line[i] = px[start + i * step]
            for (i in 0 until n) {
                var r = 0; var g = 0; var b = 0
                for (d in -radius..radius) { val c = line[(i + d).coerceIn(0, n - 1)]; r += c shr 16 and 255; g += c shr 8 and 255; b += c and 255 }
                val k = 2 * radius + 1
                px[start + i * step] = (255 shl 24) or (r / k shl 16) or (g / k shl 8) or (b / k)
            }
        }
        for (y in 0 until h) run(y * w, 1, w)
        for (x in 0 until w) run(x, w, h)
    }

    /** Blurring greys colours out, so put some back. */
    private fun enrich(c: Int): Int {
        val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255
        val grey = (r * 30 + g * 59 + b * 11) / 100
        val calm = if (dark) grey - grey * grey * 45 / 25_500 else grey + (255 - grey) * (255 - grey) * 40 / 25_500
        fun up(v: Int) = (calm + (v - grey) * 13 / 10).coerceIn(0, 255)
        return (255 shl 24) or (up(r) shl 16) or (up(g) shl 8) or up(b)
    }
}

/** The early sky behind pages that aren't posts. */
@Composable
fun Dawn(modifier: Modifier = Modifier) {
    val ground = MaterialTheme.colorScheme.background
    val sky = if (LocalDark.current) listOf(Color(0xFF1C3A5E), Color(0xFF22324A), Color(0xFF4A3524)) else listOf(Color(0xFFBBD3EC), Color(0xFFDDE6F2), Color(0xFFFBE3C6))
    Box(modifier.fillMaxSize().background(ground).background(Brush.verticalGradient(0f to sky[0].copy(alpha = .75f), .32f to sky[1].copy(alpha = .35f), .62f to ground.copy(alpha = 0f), 1f to sky[2].copy(alpha = .55f))))
}
