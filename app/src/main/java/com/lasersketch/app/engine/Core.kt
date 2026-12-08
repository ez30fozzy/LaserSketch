package com.lasersketch.app.engine

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Final image: 8-bit gray pixels. When [oneBit] every pixel is 0 or 255. */
class Rendered(val w: Int, val h: Int, val px: ByteArray, val oneBit: Boolean)

/** Soft mask, 0 = background, 1 = subject. */
class AlphaMask(val w: Int, val h: Int, val a: FloatArray) {

    /** Bilinear lookup with u, v in 0..1. */
    fun sample(u: Float, v: Float): Float {
        val fx = (u * w - 0.5f).coerceIn(0f, (w - 1).toFloat())
        val fy = (v * h - 0.5f).coerceIn(0f, (h - 1).toFloat())
        val x0 = fx.toInt()
        val y0 = fy.toInt()
        val x1 = min(x0 + 1, w - 1)
        val y1 = min(y0 + 1, h - 1)
        val tx = fx - x0
        val ty = fy - y0
        val top = a[y0 * w + x0] * (1 - tx) + a[y0 * w + x1] * tx
        val bot = a[y1 * w + x0] * (1 - tx) + a[y1 * w + x1] * tx
        return top * (1 - ty) + bot * ty
    }

    /** Sharpen the raw confidence around [threshold] and feather the edge by [featherPct] of the long side. */
    fun refined(threshold: Float, featherPct: Float): AlphaMask {
        val out = FloatArray(a.size)
        val lo = threshold - 0.2f
        val hi = threshold + 0.2f
        for (i in a.indices) {
            val t = ((a[i] - lo) / (hi - lo)).coerceIn(0f, 1f)
            out[i] = t * t * (3f - 2f * t)
        }
        val sigma = featherPct / 100f * max(w, h)
        return if (sigma >= 0.6f) AlphaMask(w, h, Blur.gaussian(out, w, h, sigma)) else AlphaMask(w, h, out)
    }
}

object Blur {
    /** Gaussian approximation: three box blurs. Edge pixels are clamped. Returns a new array. */
    fun gaussian(src: FloatArray, w: Int, h: Int, sigma: Float): FloatArray {
        val ideal = sqrt(4.0 * sigma * sigma + 1.0)
        val r = (((ideal - 1.0) / 2.0).roundToInt()).coerceIn(1, max(1, (min(w, h) - 1) / 2))
        var a = src.copyOf()
        var b = FloatArray(src.size)
        repeat(3) {
            blurH(a, b, w, h, r)
            blurV(b, a, w, h, r)
        }
        return a
    }

    private fun blurH(src: FloatArray, dst: FloatArray, w: Int, h: Int, r: Int) {
        val inv = 1.0 / (2 * r + 1)
        for (y in 0 until h) {
            val row = y * w
            var sum = 0.0
            for (i in -r..r) sum += src[row + i.coerceIn(0, w - 1)]
            for (x in 0 until w) {
                dst[row + x] = (sum * inv).toFloat()
                val add = min(x + r + 1, w - 1)
                val rem = max(x - r, 0)
                sum += (src[row + add] - src[row + rem]).toDouble()
            }
        }
    }

    private fun blurV(src: FloatArray, dst: FloatArray, w: Int, h: Int, r: Int) {
        val inv = 1.0 / (2 * r + 1)
        val sum = DoubleArray(w)
        for (i in -r..r) {
            val row = i.coerceIn(0, h - 1) * w
            for (x in 0 until w) sum[x] += src[row + x]
        }
        for (y in 0 until h) {
            val o = y * w
            for (x in 0 until w) dst[o + x] = (sum[x] * inv).toFloat()
            val add = min(y + r + 1, h - 1) * w
            val rem = max(y - r, 0) * w
            for (x in 0 until w) sum[x] += (src[add + x] - src[rem + x]).toDouble()
        }
    }
}

object Tone {
    /** Pencil sketch by colour dodge: gray / blur(gray), then line strength and a little tone from the photo. */
    fun pencil(gray: FloatArray, w: Int, h: Int, p: Params): ByteArray {
        val sigma = max(1f, p.detail / 100f * max(w, h))
        val blur = Blur.gaussian(gray, w, h, sigma)
        val lut = FloatArray(1021) { 255f * (it / 1020f).toDouble().pow(p.strength.toDouble()).toFloat() }
        val out = ByteArray(gray.size)
        val shade = p.shading.coerceIn(0f, 1f)
        for (i in gray.indices) {
            val g = gray[i]
            val dodge = min(255f, 256f * g / (blur[i] + 1f))
            val line = lut[(dodge * 4f + 0.5f).toInt().coerceIn(0, 1020)]
            val tone = (1f - shade) + shade * (g / 255f)
            out[i] = (line * tone + 0.5f).toInt().coerceIn(0, 255).toByte()
        }
        return out
    }

    fun grayToBytes(gray: FloatArray): ByteArray =
        ByteArray(gray.size) { (gray[it] + 0.5f).toInt().coerceIn(0, 255).toByte() }

    /** Stretch levels so the darkest ~0.3% maps to black and the 97th percentile maps to white (AI sketches often have tinted paper). */
    fun autoLevels(gray: FloatArray) {
        val hist = IntArray(256)
        for (v in gray) hist[v.toInt().coerceIn(0, 255)]++
        val n = gray.size
        var acc = 0
        var lo = 0
        while (lo < 255 && acc + hist[lo] < n * 0.003) { acc += hist[lo]; lo++ }
        acc = 0
        var hi = 255
        while (hi > 1 && acc + hist[hi] < n * 0.03) { acc += hist[hi]; hi-- }
        if (hi - lo < 32) return
        val scale = 255f / (hi - lo)
        for (i in gray.indices) gray[i] = ((gray[i] - lo) * scale).coerceIn(0f, 255f)
    }

    fun levelsLut(p: Params): ByteArray {
        val lut = ByteArray(256)
        val cf = if (p.contrast >= 0) 1f + p.contrast / 50f else 1f + p.contrast / 100f
        val invGamma = 1.0 / p.gamma.coerceAtLeast(0.1f)
        for (i in 0..255) {
            var x = i / 255f + p.brightness / 200f
            x = ((x - 0.5f) * cf + 0.5f).coerceIn(0f, 1f)
            x = x.toDouble().pow(invGamma).toFloat()
            if (p.invert) x = 1f - x
            lut[i] = (x * 255f + 0.5f).toInt().coerceIn(0, 255).toByte()
        }
        return lut
    }

    fun applyLut(px: ByteArray, lut: ByteArray) {
        for (i in px.indices) px[i] = lut[px[i].toInt() and 255]
    }

    /** Blend toward white (paper) where the mask says background. [crop] maps output pixels into the mask's source space. */
    fun applyMask(px: ByteArray, w: Int, h: Int, crop: CropRect, mask: AlphaMask) {
        for (y in 0 until h) {
            val v = crop.top + (y + 0.5f) / h * crop.height
            for (x in 0 until w) {
                val u = crop.left + (x + 0.5f) / w * crop.width
                val a = mask.sample(u, v)
                val i = y * w + x
                val cur = px[i].toInt() and 255
                px[i] = (cur * a + 255f * (1f - a) + 0.5f).toInt().coerceIn(0, 255).toByte()
            }
        }
    }
}
