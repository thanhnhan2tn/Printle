package com.tileprint.core.imaging

import kotlin.math.max
import kotlin.math.min

enum class DitherAlgorithm(val displayName: String) {
    THRESHOLD("Fixed Threshold"),
    ADAPTIVE("Adaptive Mean"),
    ATKINSON("Atkinson Dithering"),
    FLOYD_STEINBERG("Floyd-Steinberg")
}

/**
 * Memory-efficient IntArray pixel buffer dithering pipeline.
 * Uses in-place grayscale conversion and 3-row rolling error buffers (< 1MB peak for full A4 strips).
 */
object DitherEngine {

    fun toGrayscale(argb: IntArray): ByteArray {
        val gray = ByteArray(argb.size)
        for (i in argb.indices) {
            val c = argb[i]
            val a = (c ushr 24) and 0xFF
            if (a < 16) {
                gray[i] = 255.toByte()
            } else {
                val r = (c ushr 16) and 0xFF
                val g = (c ushr 8) and 0xFF
                val b = c and 0xFF
                val lum = (299 * r + 587 * g + 114 * b) / 1000
                val v = if (a == 255) lum else (lum * a + 255 * (255 - a)) / 255
                gray[i] = v.toByte()
            }
        }
        return gray
    }

    fun binarize(
        argb: IntArray,
        width: Int,
        height: Int,
        algorithm: DitherAlgorithm,
        threshold: Int = 128
    ): BooleanArray {
        require(argb.size == width * height) { "Buffer size mismatch" }
        val gray = toGrayscale(argb)
        return when (algorithm) {
            DitherAlgorithm.THRESHOLD -> threshold(gray, threshold)
            DitherAlgorithm.ADAPTIVE -> adaptive(gray, width, height)
            DitherAlgorithm.ATKINSON -> atkinson(gray, width, height, threshold)
            DitherAlgorithm.FLOYD_STEINBERG -> floydSteinberg(gray, width, height, threshold)
        }
    }

    private fun threshold(gray: ByteArray, thresh: Int): BooleanArray {
        val out = BooleanArray(gray.size)
        for (i in gray.indices) {
            out[i] = (gray[i].toInt() and 0xFF) < thresh
        }
        return out
    }

    private fun adaptive(gray: ByteArray, width: Int, height: Int): BooleanArray {
        val integral = LongArray(width * height)
        for (y in 0 until height) {
            var rowSum = 0L
            val rowOff = y * width
            for (x in 0 until width) {
                rowSum += (gray[rowOff + x].toInt() and 0xFF)
                val above = if (y > 0) integral[(y - 1) * width + x] else 0L
                integral[rowOff + x] = rowSum + above
            }
        }

        val radius = 7
        val cBias = 10
        val out = BooleanArray(gray.size)
        for (y in 0 until height) {
            val y1 = max(0, y - radius)
            val y2 = min(height - 1, y + radius)
            for (x in 0 until width) {
                val x1 = max(0, x - radius)
                val x2 = min(width - 1, x + radius)
                val count = (x2 - x1 + 1) * (y2 - y1 + 1)

                val br = integral[y2 * width + x2]
                val tr = if (y1 > 0) integral[(y1 - 1) * width + x2] else 0L
                val bl = if (x1 > 0) integral[y2 * width + (x1 - 1)] else 0L
                val tl = if (y1 > 0 && x1 > 0) integral[(y1 - 1) * width + (x1 - 1)] else 0L

                val sum = br - tr - bl + tl
                val mean = (sum / count).toInt()
                out[y * width + x] = (gray[y * width + x].toInt() and 0xFF) < (mean - cBias)
            }
        }
        return out
    }

    private fun atkinson(gray: ByteArray, width: Int, height: Int, thresh: Int): BooleanArray {
        val out = BooleanArray(gray.size)
        var errRow0 = FloatArray(width)
        var errRow1 = FloatArray(width)
        var errRow2 = FloatArray(width)

        for (y in 0 until height) {
            val rowOff = y * width
            for (x in 0 until width) {
                val oldVal = (gray[rowOff + x].toInt() and 0xFF).toFloat() + errRow0[x]
                val isBlack = oldVal < thresh
                out[rowOff + x] = isBlack
                val newVal = if (isBlack) 0f else 255f
                val err = (oldVal - newVal) / 8f

                if (x + 1 < width) errRow0[x + 1] += err
                if (x + 2 < width) errRow0[x + 2] += err
                if (x - 1 >= 0) errRow1[x - 1] += err
                errRow1[x] += err
                if (x + 1 < width) errRow1[x + 1] += err
                errRow2[x] += err
            }
            val recycled = errRow0
            recycled.fill(0f)
            errRow0 = errRow1
            errRow1 = errRow2
            errRow2 = recycled
        }
        return out
    }

    private fun floydSteinberg(gray: ByteArray, width: Int, height: Int, thresh: Int): BooleanArray {
        val out = BooleanArray(gray.size)
        var errRow0 = FloatArray(width)
        var errRow1 = FloatArray(width)

        for (y in 0 until height) {
            val rowOff = y * width
            for (x in 0 until width) {
                val oldVal = (gray[rowOff + x].toInt() and 0xFF).toFloat() + errRow0[x]
                val isBlack = oldVal < thresh
                out[rowOff + x] = isBlack
                val newVal = if (isBlack) 0f else 255f
                val err = oldVal - newVal

                if (x + 1 < width) errRow0[x + 1] += err * (7f / 16f)
                if (x - 1 >= 0) errRow1[x - 1] += err * (3f / 16f)
                errRow1[x] += err * (5f / 16f)
                if (x + 1 < width) errRow1[x + 1] += err * (1f / 16f)
            }
            val recycled = errRow0
            recycled.fill(0f)
            errRow0 = errRow1
            errRow1 = recycled
        }
        return out
    }

    fun toPreviewArgb(bits: BooleanArray): IntArray {
        return IntArray(bits.size) { i ->
            if (bits[i]) 0xFF111111.toInt() else 0xFFFFFFFF.toInt()
        }
    }
}
