package com.lasersketch.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.lasersketch.app.engine.CropRect
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class Handle { NONE, MOVE, TL, TR, BL, BR, L, R, T, B }

/**
 * Photo with a draggable crop box. Drag inside to move, drag a corner to resize.
 * With a free crop (ratio == null) the edges can be dragged too; with a fixed ratio the corners keep it.
 */
@Composable
fun CropEditor(
    bitmap: Bitmap,
    crop: CropRect,
    ratio: Float?,
    onCrop: (CropRect) -> Unit,
    modifier: Modifier = Modifier,
) {
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val latestCrop by rememberUpdatedState(crop)
    val latestRatio by rememberUpdatedState(ratio)
    val latestOnCrop by rememberUpdatedState(onCrop)
    val density = LocalDensity.current
    val grab = with(density) { 30.dp.toPx() }
    val minSide = with(density) { 56.dp.toPx() }

    Canvas(
        modifier.pointerInput(bitmap) {
            var handle = Handle.NONE
            var start = Rect.Zero
            var total = Offset.Zero
            detectDragGestures(
                onDragStart = { pos ->
                    val img = fitRect(Size(size.width.toFloat(), size.height.toFloat()), bitmap.width, bitmap.height)
                    start = cropToRect(latestCrop, img)
                    total = Offset.Zero
                    handle = hitTest(pos, start, grab, latestRatio == null)
                },
                onDrag = { change, delta ->
                    if (handle != Handle.NONE) {
                        change.consume()
                        total += delta
                        val img = fitRect(Size(size.width.toFloat(), size.height.toFloat()), bitmap.width, bitmap.height)
                        val r = applyDrag(handle, start, total, img, latestRatio, minSide)
                        latestOnCrop(rectToCrop(r, img))
                    }
                },
            )
        },
    ) {
        val img = fitRect(size, bitmap.width, bitmap.height)
        drawImage(
            image = image,
            dstOffset = IntOffset(img.left.roundToInt(), img.top.roundToInt()),
            dstSize = IntSize(img.width.roundToInt(), img.height.roundToInt()),
            filterQuality = FilterQuality.Medium,
        )
        val r = cropToRect(crop, img)
        val dim = Color(0xAA000000)
        drawRect(dim, Offset(img.left, img.top), Size(img.width, r.top - img.top))
        drawRect(dim, Offset(img.left, r.bottom), Size(img.width, img.bottom - r.bottom))
        drawRect(dim, Offset(img.left, r.top), Size(r.left - img.left, r.height))
        drawRect(dim, Offset(r.right, r.top), Size(img.right - r.right, r.height))

        val thin = Color(0x88FFFFFF)
        for (i in 1..2) {
            val x = r.left + r.width * i / 3f
            val y = r.top + r.height * i / 3f
            drawLine(thin, Offset(x, r.top), Offset(x, r.bottom), 1.dp.toPx())
            drawLine(thin, Offset(r.left, y), Offset(r.right, y), 1.dp.toPx())
        }
        drawRect(Color.White, r.topLeft, r.size, style = Stroke(2.dp.toPx()))
        val accent = Color(0xFFFFB74D)
        for (c in listOf(r.topLeft, r.topRight, r.bottomLeft, r.bottomRight)) {
            drawCircle(Color.White, 9.dp.toPx(), c)
            drawCircle(accent, 6.dp.toPx(), c)
        }
    }
}

private fun fitRect(canvas: Size, bw: Int, bh: Int): Rect {
    val s = min(canvas.width / bw, canvas.height / bh)
    val w = bw * s
    val h = bh * s
    val l = (canvas.width - w) / 2f
    val t = (canvas.height - h) / 2f
    return Rect(l, t, l + w, t + h)
}

private fun cropToRect(c: CropRect, img: Rect) = Rect(
    img.left + c.left * img.width,
    img.top + c.top * img.height,
    img.left + c.right * img.width,
    img.top + c.bottom * img.height,
)

private fun rectToCrop(r: Rect, img: Rect) = CropRect(
    ((r.left - img.left) / img.width).coerceIn(0f, 1f),
    ((r.top - img.top) / img.height).coerceIn(0f, 1f),
    ((r.right - img.left) / img.width).coerceIn(0f, 1f),
    ((r.bottom - img.top) / img.height).coerceIn(0f, 1f),
)

private fun hitTest(p: Offset, r: Rect, grab: Float, edges: Boolean): Handle {
    fun near(a: Offset) = (p - a).getDistance() <= grab
    return when {
        near(r.topLeft) -> Handle.TL
        near(r.topRight) -> Handle.TR
        near(r.bottomLeft) -> Handle.BL
        near(r.bottomRight) -> Handle.BR
        edges && abs(p.x - r.left) <= grab && p.y in r.top..r.bottom -> Handle.L
        edges && abs(p.x - r.right) <= grab && p.y in r.top..r.bottom -> Handle.R
        edges && abs(p.y - r.top) <= grab && p.x in r.left..r.right -> Handle.T
        edges && abs(p.y - r.bottom) <= grab && p.x in r.left..r.right -> Handle.B
        r.contains(p) -> Handle.MOVE
        else -> Handle.NONE
    }
}

/** New crop rectangle (in canvas pixels) for a drag of [d] from the [s] rectangle that was grabbed at [h]. */
private fun applyDrag(h: Handle, s: Rect, d: Offset, img: Rect, ratio: Float?, minSide: Float): Rect {
    if (h == Handle.MOVE) {
        val dx = d.x.coerceIn(img.left - s.left, img.right - s.right)
        val dy = d.y.coerceIn(img.top - s.top, img.bottom - s.bottom)
        return s.translate(dx, dy)
    }
    if (h == Handle.TL || h == Handle.TR || h == Handle.BL || h == Handle.BR) {
        val sx = if (h == Handle.TL || h == Handle.BL) -1f else 1f
        val sy = if (h == Handle.TL || h == Handle.TR) -1f else 1f
        val ax = if (sx < 0) s.right else s.left   // the opposite corner stays put
        val ay = if (sy < 0) s.bottom else s.top
        val cx = (if (sx < 0) s.left else s.right) + d.x
        val cy = (if (sy < 0) s.top else s.bottom) + d.y
        var w = ((cx - ax) * sx).coerceAtLeast(minSide)
        var ht = ((cy - ay) * sy).coerceAtLeast(minSide)
        val maxW = if (sx < 0) ax - img.left else img.right - ax
        val maxH = if (sy < 0) ay - img.top else img.bottom - ay
        if (ratio != null) {
            w = max(w, ht * ratio)
            ht = w / ratio
            if (w > maxW) { w = maxW; ht = w / ratio }
            if (ht > maxH) { ht = maxH; w = ht * ratio }
        } else {
            w = min(w, maxW)
            ht = min(ht, maxH)
        }
        val l = if (sx < 0) ax - w else ax
        val t = if (sy < 0) ay - ht else ay
        return Rect(l, t, l + w, t + ht)
    }
    var l = s.left
    var t = s.top
    var r = s.right
    var b = s.bottom
    when (h) {
        Handle.L -> l = (s.left + d.x).coerceIn(img.left, s.right - minSide)
        Handle.R -> r = (s.right + d.x).coerceIn(s.left + minSide, img.right)
        Handle.T -> t = (s.top + d.y).coerceIn(img.top, s.bottom - minSide)
        Handle.B -> b = (s.bottom + d.y).coerceIn(s.top + minSide, img.bottom)
        else -> Unit
    }
    return Rect(l, t, r, b)
}
