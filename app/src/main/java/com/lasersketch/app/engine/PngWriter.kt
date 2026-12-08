package com.lasersketch.app.engine

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import kotlin.math.roundToInt

/**
 * Minimal PNG encoder for grayscale images. Writes a pHYs chunk so laser software
 * (LightBurn, xTool Creative Space, ...) imports the picture at its real physical size.
 * One-bit images are stored at 1 bit per pixel, which keeps dithered files very small.
 */
object PngWriter {
    private val SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    fun encode(img: Rendered, dpi: Int): ByteArray {
        val out = ByteArrayOutputStream(maxOf(1024, img.w * img.h / (if (img.oneBit) 16 else 3)))
        out.write(SIGNATURE)

        val ihdr = ByteArrayOutputStream().also {
            DataOutputStream(it).apply {
                writeInt(img.w)
                writeInt(img.h)
                writeByte(if (img.oneBit) 1 else 8) // bit depth
                writeByte(0)                        // colour type: grayscale
                writeByte(0)                        // compression
                writeByte(0)                        // filter
                writeByte(0)                        // no interlace
            }
        }.toByteArray()
        chunk(out, "IHDR", ihdr)

        val ppm = (dpi / 0.0254).roundToInt()
        val phys = ByteArrayOutputStream().also {
            DataOutputStream(it).apply { writeInt(ppm); writeInt(ppm); writeByte(1) }
        }.toByteArray()
        chunk(out, "pHYs", phys)

        val idat = ByteArrayOutputStream(maxOf(1024, img.w * img.h / (if (img.oneBit) 16 else 3)))
        val deflater = Deflater(6)
        DeflaterOutputStream(idat, deflater, 1 shl 16).use { z ->
            if (img.oneBit) {
                val rowBytes = (img.w + 7) / 8
                val row = ByteArray(1 + rowBytes)
                for (y in 0 until img.h) {
                    java.util.Arrays.fill(row, 0.toByte())
                    val base = y * img.w
                    for (x in 0 until img.w) {
                        if ((img.px[base + x].toInt() and 255) >= 128) {
                            val idx = 1 + (x shr 3)
                            row[idx] = (row[idx].toInt() or (0x80 shr (x and 7))).toByte()
                        }
                    }
                    z.write(row)
                }
            } else {
                val row = ByteArray(1 + img.w)
                for (y in 0 until img.h) {
                    System.arraycopy(img.px, y * img.w, row, 1, img.w)
                    z.write(row)
                }
            }
        }
        deflater.end()
        chunk(out, "IDAT", idat.toByteArray())
        chunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun chunk(out: OutputStream, type: String, data: ByteArray) {
        val d = DataOutputStream(out)
        val t = type.toByteArray(Charsets.US_ASCII)
        d.writeInt(data.size)
        d.write(t)
        d.write(data)
        val crc = CRC32()
        crc.update(t)
        crc.update(data)
        d.writeInt(crc.value.toInt())
        d.flush()
    }
}
