package com.cleanslate.app

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize

const val MAX_ZOOM = 5f
const val DOUBLE_TAP_ZOOM = 2.5f

/** Scale and pan of a zoomable photo, kept inside the photo's bounds. */
@Stable
class ZoomState {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set

    val zoomed: Boolean get() = scale > 1.01f

    /** Zooms by [zoom] around [centroid] (local coordinates) and pans by [pan]. */
    fun transform(zoom: Float, pan: Offset, centroid: Offset, size: IntSize) {
        val old = scale
        val new = (old * zoom).coerceIn(1f, MAX_ZOOM)
        val q = centroid - Offset(size.width / 2f, size.height / 2f)
        val o = q + pan - (q - offset) * (new / old)
        scale = new
        offset = clamp(o, new, size)
        if (!zoomed) reset()
    }

    fun pan(delta: Offset, size: IntSize) {
        offset = clamp(offset + delta, scale, size)
    }

    fun toggle(tap: Offset, size: IntSize) {
        if (zoomed) reset() else transform(DOUBLE_TAP_ZOOM, Offset.Zero, tap, size)
    }

    fun reset() {
        scale = 1f
        offset = Offset.Zero
    }

    private fun clamp(o: Offset, s: Float, size: IntSize): Offset {
        val mx = (s - 1f) * size.width / 2f
        val my = (s - 1f) * size.height / 2f
        return Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my))
    }
}

/** Applies the zoom to the content it is placed on. */
fun Modifier.zoomed(state: ZoomState): Modifier = graphicsLayer {
    scaleX = state.scale
    scaleY = state.scale
    translationX = state.offset.x
    translationY = state.offset.y
}

/** Pinch to zoom, drag to pan while zoomed, double-tap to zoom in or out. */
fun Modifier.zoomable(state: ZoomState): Modifier = this
    .pointerInput(state) { detectTapGestures(onDoubleTap = { state.toggle(it, size) }) }
    .pointerInput(state) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            do {
                val event = awaitPointerEvent()
                val pressed = event.changes.count { it.pressed }
                if (pressed >= 2) {
                    state.transform(event.calculateZoom(), event.calculatePan(), event.calculateCentroid(), size)
                    event.changes.forEach { it.consume() }
                } else if (pressed == 1 && state.zoomed) {
                    val pan = event.calculatePan()
                    if (pan != Offset.Zero) {
                        state.pan(pan, size)
                        event.changes.forEach { it.consume() }
                    }
                }
            } while (event.changes.any { it.pressed })
        }
    }
