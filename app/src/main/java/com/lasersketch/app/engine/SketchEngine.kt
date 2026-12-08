package com.lasersketch.app.engine

import android.graphics.Bitmap
import kotlin.math.roundToInt

/** Android-side glue: bitmap cropping/scaling and the full render pipeline. */
object SketchEngine {

    /**
     * Crop -> grayscale -> sketch -> background cut-out -> tone -> invert -> dither.
     *
     * @param aiBase an AI-generated sketch of the same crop; used instead of the local sketch when [Params.useAi] is set
     * @param previewScale output size / final size, so pattern sizes in the preview match the export
     */
    fun render(
        source: Bitmap,
        p: Params,
        outW: Int,
        outH: Int,
        mask: AlphaMask?,
        aiBase: Bitmap?,
        previewScale: Float = 1f,
    ): Rendered {
        val px: ByteArray
        if (p.useAi && aiBase != null) {
            val gray = toGray(cropScaled(aiBase, CropRect.FULL, outW, outH))
            Tone.autoLevels(gray)
            px = Tone.grayToBytes(gray)
        } else {
            val gray = toGray(cropScaled(source, p.crop, outW, outH))
            px = when (p.style) {
                SketchStyle.PENCIL -> Tone.pencil(gray, outW, outH, p)
                SketchStyle.GRAYSCALE -> Tone.grayToBytes(gray)
            }
            if (p.removeBg && mask != null) {
                Tone.applyMask(px, outW, outH, p.crop, mask.refined(p.bgThreshold, p.feather))
            }
        }
        Tone.applyLut(px, Tone.levelsLut(p))
        Dither.apply(px, outW, outH, p.dither, p.threshold, p.ditherScale * previewScale)
        return Rendered(outW, outH, px, p.dither != DitherMethod.NONE)
    }

    /** Crops [crop] out of [src] and scales it to exactly outW x outH, halving first so large reductions stay clean. */
    fun cropScaled(src: Bitmap, crop: CropRect, outW: Int, outH: Int): Bitmap {
        val x0 = (crop.left * src.width).roundToInt().coerceIn(0, src.width - 1)
        val y0 = (crop.top * src.height).roundToInt().coerceIn(0, src.height - 1)
        val x1 = (crop.right * src.width).roundToInt().coerceIn(x0 + 1, src.width)
        val y1 = (crop.bottom * src.height).roundToInt().coerceIn(y0 + 1, src.height)
        var cur = Bitmap.createBitmap(src, x0, y0, x1 - x0, y1 - y0)
        var owned = cur !== src
        while (cur.width >= outW * 2 && cur.height >= outH * 2) {
            val next = Bitmap.createScaledBitmap(cur, cur.width / 2, cur.height / 2, true)
            if (owned && next !== cur) cur.recycle()
            cur = next
            owned = true
        }
        val result = Bitmap.createScaledBitmap(cur, outW, outH, true)
        if (owned && result !== cur) cur.recycle()
        return result
    }

    fun toGray(b: Bitmap): FloatArray {
        val w = b.width
        val h = b.height
        val out = FloatArray(w * h)
        val row = IntArray(w)
        for (y in 0 until h) {
            b.getPixels(row, 0, w, 0, y, w, 1)
            for (x in 0 until w) {
                val c = row[x]
                val a = (c ushr 24) / 255f
                val lum = 0.299f * ((c shr 16) and 255) + 0.587f * ((c shr 8) and 255) + 0.114f * (c and 255)
                out[y * w + x] = lum * a + 255f * (1f - a)
            }
        }
        return out
    }

    /** Paints everything the mask calls background white. [crop] says which part of the mask's image [region] shows. */
    fun whiten(region: Bitmap, crop: CropRect, mask: AlphaMask): Bitmap {
        val w = region.width
        val h = region.height
        val px = IntArray(w * h)
        region.getPixels(px, 0, w, 0, 0, w, h)
        for (y in 0 until h) {
            val v = crop.top + (y + 0.5f) / h * crop.height
            for (x in 0 until w) {
                val u = crop.left + (x + 0.5f) / w * crop.width
                val a = mask.sample(u, v)
                val c = px[y * w + x]
                val r = (((c shr 16) and 255) * a + 255f * (1f - a)).toInt().coerceIn(0, 255)
                val g = (((c shr 8) and 255) * a + 255f * (1f - a)).toInt().coerceIn(0, 255)
                val b = ((c and 255) * a + 255f * (1f - a)).toInt().coerceIn(0, 255)
                px[y * w + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }
}

fun Rendered.toBitmap(): Bitmap {
    val ints = IntArray(w * h)
    for (i in ints.indices) {
        val v = px[i].toInt() and 255
        ints[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
    }
    return Bitmap.createBitmap(ints, w, h, Bitmap.Config.ARGB_8888)
}
