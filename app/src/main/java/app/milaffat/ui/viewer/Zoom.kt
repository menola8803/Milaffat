package app.milaffat.ui.viewer

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged

/**
 * Ren matematik för nypzoom. Innehållet skalas runt mitten av ytan (graphicsLayer standard),
 * och förskjuts med [Offset]. En punkt q (relativ till mitten) syns på skärmen vid mitten + offset + q * scale.
 */
object ZoomMath {
    const val MIN = 1f
    const val MAX = 6f
    const val DOUBLE_TAP = 2.5f

    /** Ny offset så att punkten under [focus] (skärmkoordinat) ligger kvar under fingrarna när skalan byts. */
    fun zoomAround(scale: Float, offset: Offset, focus: Offset, newScale: Float, size: Size): Offset {
        val center = Offset(size.width / 2f, size.height / 2f)
        val rel = focus - center
        return rel - (rel - offset) * (newScale / scale)
    }

    /** Håll bilden inom kanterna: aldrig tom yta vid sidorna när man panorerar. */
    fun clamp(offset: Offset, scale: Float, size: Size): Offset {
        val maxX = (scale - 1f) * size.width / 2f
        val maxY = (scale - 1f) * size.height / 2f
        return Offset(offset.x.coerceIn(-maxX, maxX), offset.y.coerceIn(-maxY, maxY))
    }

    /** Ett steg i gesten: zoom runt fingrarnas mittpunkt, sedan panorering, sedan inom kanterna. */
    fun step(scale: Float, offset: Offset, focus: Offset, zoom: Float, pan: Offset, size: Size): Pair<Float, Offset> {
        val s = (scale * zoom).coerceIn(MIN, MAX)
        val o = zoomAround(scale, offset, focus, s, size) + pan
        return s to clamp(o, s, size)
    }

    /** Dubbeltryck: zooma in där man tryckte, eller ut igen om redan inzoomad. */
    fun doubleTap(scale: Float, offset: Offset, tap: Offset, size: Size): Pair<Float, Offset> =
        if (scale > 1.01f) MIN to Offset.Zero
        else DOUBLE_TAP to clamp(zoomAround(scale, offset, tap, DOUBLE_TAP, size), DOUBLE_TAP, size)
}

@Stable
class ZoomState {
    var scale by mutableFloatStateOf(1f)
    var offset by mutableStateOf(Offset.Zero)
    val zoomed: Boolean get() = scale > 1.01f
    fun reset() { scale = 1f; offset = Offset.Zero }
}

/**
 * Nypzoom med två fingrar runt fingrarnas mittpunkt. Inzoomad: ett finger panorerar inom kanterna.
 * Inte inzoomad: ett finger lämnas orört så att bläddring (pager) fungerar.
 */
fun Modifier.pinchZoom(state: ZoomState, key: Any?): Modifier = pointerInput(key) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        do {
            val event = awaitPointerEvent()
            val pressed = event.changes.count { it.pressed }
            val focus = event.calculateCentroid(useCurrent = true)
            // När sista fingret lyfts finns ingen mittpunkt (NaN): gör inget då.
            if ((pressed > 1 || (pressed == 1 && state.zoomed)) && focus.isSpecified && !focus.x.isNaN()) {
                val sz = Size(size.width.toFloat(), size.height.toFloat())
                val zoom = event.calculateZoom().takeIf { it.isFinite() && it > 0f } ?: 1f
                val pan = event.calculatePan().takeIf { !it.x.isNaN() && !it.y.isNaN() } ?: Offset.Zero
                val (s, o) = ZoomMath.step(state.scale, state.offset, focus, zoom, pan, sz)
                state.scale = s
                state.offset = o
                event.changes.forEach { if (it.positionChanged()) it.consume() }
            }
        } while (event.changes.any { it.pressed })
    }
}

/** Textzoom för text och docx: nyp med två fingrar ändrar textstorleken mjukt, ett finger rullar som vanligt. */
object TextZoom {
    const val MIN = 0.6f
    const val MAX = 4f
    fun next(current: Float, zoom: Float): Float = (current * zoom).coerceIn(MIN, MAX)
}

fun Modifier.pinchTextZoom(get: () -> Float, set: (Float) -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        do {
            val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
            if (event.changes.count { it.pressed } > 1) {
                val z = event.calculateZoom()
                if (z.isFinite() && z > 0f && z != 1f) set(TextZoom.next(get(), z))
                event.changes.forEach { if (it.positionChanged()) it.consume() }
            }
        } while (event.changes.any { it.pressed })
    }
}

/** Senaste textzoom i text- och docx-visaren, så att testerna kan läsa den. */
object TextZoomProbe {
    @Volatile var value: Float = 1f
}

/** Skalar all text (sp) i [content] med [scale], utan att ändra något annat. */
@androidx.compose.runtime.Composable
fun ScaledText(scale: Float, content: @androidx.compose.runtime.Composable () -> Unit) {
    val d = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, d.fontScale * scale),
        content = content,
    )
}
