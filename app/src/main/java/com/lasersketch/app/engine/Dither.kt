package com.lasersketch.app.engine

import java.util.Arrays
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt

/**
 * Converts 8-bit gray pixels to pure black/white in place (except [DitherMethod.NONE]).
 * In the finished image white means "laser fires" when Invert is on, black when it is off.
 */
object Dither {
    private const val WHITE: Byte = -1
    private const val BLACK: Byte = 0

    private class Kernel(val div: Float, val dx: IntArray, val dy: IntArray, val wt: FloatArray)

    /** Entries are (dx, dy, weight) triples. */
    private fun kernel(div: Int, vararg e: Int): Kernel {
        val n = e.size / 3
        return Kernel(
            div.toFloat(),
            IntArray(n) { e[it * 3] },
            IntArray(n) { e[it * 3 + 1] },
            FloatArray(n) { e[it * 3 + 2].toFloat() },
        )
    }

    private val FLOYD = kernel(16, 1, 0, 7, -1, 1, 3, 0, 1, 5, 1, 1, 1)
    private val ATKINSON = kernel(8, 1, 0, 1, 2, 0, 1, -1, 1, 1, 0, 1, 1, 1, 1, 1, 0, 2, 1)
    private val JARVIS = kernel(
        48, 1, 0, 7, 2, 0, 5,
        -2, 1, 3, -1, 1, 5, 0, 1, 7, 1, 1, 5, 2, 1, 3,
        -2, 2, 1, -1, 2, 3, 0, 2, 5, 1, 2, 3, 2, 2, 1,
    )
    private val STUCKI = kernel(
        42, 1, 0, 8, 2, 0, 4,
        -2, 1, 2, -1, 1, 4, 0, 1, 8, 1, 1, 4, 2, 1, 2,
        -2, 2, 1, -1, 2, 2, 0, 2, 4, 1, 2, 2, 2, 2, 1,
    )
    private val BURKES = kernel(
        32, 1, 0, 8, 2, 0, 4,
        -2, 1, 2, -1, 1, 4, 0, 1, 8, 1, 1, 4, 2, 1, 2,
    )
    private val SIERRA = kernel(
        32, 1, 0, 5, 2, 0, 3,
        -2, 1, 2, -1, 1, 4, 0, 1, 5, 1, 1, 4, 2, 1, 2,
        -1, 2, 2, 0, 2, 3, 1, 2, 2,
    )
    private val SIERRA_LITE = kernel(4, 1, 0, 2, -1, 1, 1, 0, 1, 1)

    /**
     * @param threshold cut-off for [DitherMethod.THRESHOLD], 0..255
     * @param scalePx pattern size in pixels for the ordered, halftone and line methods
     */
    fun apply(px: ByteArray, w: Int, h: Int, method: DitherMethod, threshold: Int, scalePx: Float) {
        when (method) {
            DitherMethod.NONE -> Unit
            DitherMethod.THRESHOLD -> for (i in px.indices) {
                px[i] = if ((px[i].toInt() and 255) >= threshold) WHITE else BLACK
            }
            DitherMethod.FLOYD_STEINBERG -> diffuse(px, w, h, FLOYD)
            DitherMethod.ATKINSON -> diffuse(px, w, h, ATKINSON)
            DitherMethod.JARVIS -> diffuse(px, w, h, JARVIS)
            DitherMethod.STUCKI -> diffuse(px, w, h, STUCKI)
            DitherMethod.BURKES -> diffuse(px, w, h, BURKES)
            DitherMethod.SIERRA -> diffuse(px, w, h, SIERRA)
            DitherMethod.SIERRA_LITE -> diffuse(px, w, h, SIERRA_LITE)
            DitherMethod.BAYER4 -> bayer(px, w, h, 4, scalePx)
            DitherMethod.BAYER8 -> bayer(px, w, h, 8, scalePx)
            DitherMethod.HALFTONE -> screen(px, w, h, 3f * scalePx, line = false)
            DitherMethod.LINE_SCREEN -> screen(px, w, h, 3f * scalePx, line = true)
            DitherMethod.RANDOM -> random(px)
        }
    }

    /** Error diffusion with serpentine scanning (every other row runs right to left). */
    private fun diffuse(px: ByteArray, w: Int, h: Int, k: Kernel) {
        var r0 = FloatArray(w + 4)
        var r1 = FloatArray(w + 4)
        var r2 = FloatArray(w + 4)
        val n = k.wt.size
        val inv = 1f / k.div
        for (y in 0 until h) {
            val ltr = (y and 1) == 0
            val base = y * w
            for (i in 0 until w) {
                val x = if (ltr) i else w - 1 - i
                val old = (px[base + x].toInt() and 255) + r0[x + 2]
                val out = if (old >= 128f) 255f else 0f
                px[base + x] = if (out > 0f) WHITE else BLACK
                val e = (old - out) * inv
                if (e != 0f) {
                    for (j in 0 until n) {
                        val xx = x + 2 + (if (ltr) k.dx[j] else -k.dx[j])
                        val add = e * k.wt[j]
                        when (k.dy[j]) {
                            0 -> r0[xx] += add
                            1 -> r1[xx] += add
                            else -> r2[xx] += add
                        }
                    }
                }
            }
            val t = r0
            r0 = r1
            r1 = r2
            r2 = t
            Arrays.fill(t, 0f)
        }
    }

    private fun bayerMatrix(size: Int): IntArray {
        var m = intArrayOf(0)
        var n = 1
        while (n < size) {
            val n2 = n * 2
            val nm = IntArray(n2 * n2)
            for (y in 0 until n) {
                for (x in 0 until n) {
                    val v = 4 * m[y * n + x]
                    nm[y * n2 + x] = v
                    nm[y * n2 + x + n] = v + 2
                    nm[(y + n) * n2 + x] = v + 3
                    nm[(y + n) * n2 + x + n] = v + 1
                }
            }
            m = nm
            n = n2
        }
        return m
    }

    private fun bayer(px: ByteArray, w: Int, h: Int, n: Int, scalePx: Float) {
        val m = bayerMatrix(n)
        val s = scalePx.roundToInt().coerceAtLeast(1)
        val nn = n * n
        val thr = FloatArray(nn) { (m[it] + 0.5f) / nn * 255f }
        for (y in 0 until h) {
            val my = ((y / s) % n) * n
            for (x in 0 until w) {
                val i = y * w + x
                px[i] = if ((px[i].toInt() and 255) > thr[my + (x / s) % n]) WHITE else BLACK
            }
        }
    }

    /** Clustered-dot halftone or line screen, rotated 45 degrees. A pixel is white when it is brighter than the spot function. */
    private fun screen(px: ByteArray, w: Int, h: Int, period: Float, line: Boolean) {
        val c = 0.70710678f
        val inv = 1f / period.coerceAtLeast(2f)
        val twoPi = (2.0 * PI).toFloat()
        for (y in 0 until h) {
            for (x in 0 until w) {
                val i = y * w + x
                val v = px[i].toInt() and 255
                if (v >= 254) { px[i] = WHITE; continue }
                if (v <= 1) { px[i] = BLACK; continue }
                val u = (x * c + y * c) * inv
                val spot = if (line) {
                    0.5f + 0.5f * cos(twoPi * u)
                } else {
                    val t = (-x * c + y * c) * inv
                    0.5f + 0.25f * (cos(twoPi * u) + cos(twoPi * t))
                }
                px[i] = if (v / 255f > spot) WHITE else BLACK
            }
        }
    }

    private fun random(px: ByteArray) {
        val rnd = java.util.Random(7)
        for (i in px.indices) {
            px[i] = if ((px[i].toInt() and 255) > rnd.nextInt(255)) WHITE else BLACK
        }
    }
}
