package com.tileprint.core.imaging

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint

/**
 * Pure Kotlin offline Code128B Barcode & QR Code (Version 2/3/4 Byte mode with Reed-Solomon ECC)
 * generator with zero third-party dependencies.
 */
object BarcodeGenerator {

    // Code 128 patterns (11 modules per symbol, stop = 13 modules)
    private val CODE128_PATTERNS = arrayOf(
        "11011001100", "11001101100", "11001100110", "10010011000", "10010001100",
        "10001001100", "10011001000", "10011000100", "10001100100", "11001001000",
        "11001000100", "11000100100", "10110011100", "10011011100", "10011001110",
        "10111001100", "10011101100", "10011100110", "11001110010", "11001011100",
        "11001001110", "11011100100", "11001110100", "11101101110", "11101001100",
        "11100101100", "11100100110", "11101100100", "11100110100", "11100110010",
        "11011011000", "11011000110", "11000110110", "10100011000", "10001011000",
        "10001000110", "10110001000", "10001101000", "10001100010", "11010001000",
        "11000101000", "11000100010", "10110111000", "10110001110", "10001101110",
        "10111011000", "10111000110", "10001110110", "11101110110", "11010001110",
        "11000101110", "11011101000", "11011100010", "11011101110", "11101011000",
        "11101000110", "11100010110", "11101101000", "11101100010", "11100011010",
        "11101111010", "11001000010", "11110001010", "10100110000", "10100001100",
        "10010110000", "10010000110", "10000101100", "10000100110", "10110010000",
        "10110000100", "10011010000", "10011000010", "10000110100", "10000110010",
        "11000010010", "11001010000", "11110111010", "11000010100", "10001111010",
        "10100111100", "10010111100", "10010011110", "10111100100", "10011110100",
        "10011110010", "11110100100", "11110010100", "11110010010", "11011011110",
        "11011110110", "11110110110", "10101111000", "10100011110", "10001011110",
        "10111101000", "10111100010", "11110101000", "11110100010", "10111011110",
        "10111101110", "11101011110", "11110101110", "11010000100", "11010010000",
        "11010011100", "1100011101011"
    )

    fun generateCode128(text: String, targetWidth: Int, height: Int = 80): Bitmap {
        val clean = text.ifEmpty { "PRINTILE" }.map { ch ->
            if (ch.code in 32..126) ch else '?'
        }.joinToString("")

        val startCodeB = 104
        val stopCode = 106
        val codes = mutableListOf(startCodeB)
        var checksum = startCodeB
        clean.forEachIndexed { idx, ch ->
            val v = ch.code - 32
            codes.add(v)
            checksum += v * (idx + 1)
        }
        codes.add(checksum % 103)
        codes.add(stopCode)

        val bits = StringBuilder()
        for (c in codes) {
            bits.append(CODE128_PATTERNS[c])
        }

        val totalModules = bits.length
        val quietZone = 10
        val modulePx = maxOf(1, (targetWidth - quietZone * 2) / totalModules)
        val barWidth = totalModules * modulePx
        val bmp = Bitmap.createBitmap(targetWidth, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)

        val startX = maxOf(0, (targetWidth - barWidth) / 2)
        val paint = Paint().apply { color = Color.BLACK; style = Paint.Style.FILL }
        for (i in bits.indices) {
            if (bits[i] == '1') {
                val x = (startX + i * modulePx).toFloat()
                canvas.drawRect(x, 4f, x + modulePx, (height - 4).toFloat(), paint)
            }
        }
        return bmp
    }

    /**
     * Pure-Kotlin QR Code generator (Versions 1..6, Error Correction L, Byte mode).
     * Produces a crisp, scannable ISO/IEC 18004 QR Code bitmap.
     */
    fun generateQrCode(content: String, sizePx: Int = 200): Bitmap {
        val dataBytes = content.toByteArray(Charsets.UTF_8)
        // Version capacities for EC Level L (Byte mode):
        // V1: 17, V2: 32, V3: 53, V4: 78, V5: 106, V6: 134
        val versionSpecs = arrayOf(
            // (ver, size, dataCodewords, eccCodewordsPerBlock)
            intArrayOf(1, 21, 19, 7),
            intArrayOf(2, 25, 34, 10),
            intArrayOf(3, 29, 55, 15),
            intArrayOf(4, 33, 80, 20),
            intArrayOf(5, 37, 108, 26),
            intArrayOf(6, 41, 136, 36) // V6 has 2 blocks of 68 data + 18 ecc; keep V1..V5 single-block for simplicity
        )
        val maxLen = minOf(dataBytes.size, 106)
        val payload = dataBytes.copyOfRange(0, maxLen)
        val spec = versionSpecs.firstOrNull { payload.size <= (it[2] - 2) } ?: versionSpecs[4]
        val version = spec[0]
        val dim = spec[1]
        val totalDataCw = spec[2]
        val eccCount = spec[3]

        // Encode bit stream: Mode 0100 (Byte), 8-bit length, payload, terminator, pad
        val bits = mutableListOf<Int>()
        fun pushBits(value: Int, count: Int) {
            for (b in count - 1 downTo 0) {
                bits.add((value ushr b) and 1)
            }
        }
        pushBits(0b0100, 4)
        pushBits(payload.size, 8)
        for (b in payload) pushBits(b.toInt() and 0xFF, 8)
        val maxBits = totalDataCw * 8
        pushBits(0, minOf(4, maxBits - bits.size))
        while (bits.size % 8 != 0) bits.add(0)
        var padToggle = 0
        while (bits.size < maxBits) {
            pushBits(if (padToggle % 2 == 0) 0xEC else 0x11, 8)
            padToggle++
        }

        val dataCw = IntArray(totalDataCw) { i ->
            var v = 0
            for (b in 0 until 8) v = (v shl 1) or bits[i * 8 + b]
            v
        }
        val eccCw = reedSolomonEcc(dataCw, eccCount)
        val allCw = dataCw + eccCw

        val matrix = Array(dim) { IntArray(dim) { -1 } } // -1 = unset, 0 = white, 1 = black
        val isFunc = Array(dim) { BooleanArray(dim) }

        fun setModule(x: Int, y: Int, black: Boolean, func: Boolean = true) {
            if (x in 0 until dim && y in 0 until dim) {
                matrix[y][x] = if (black) 1 else 0
                if (func) isFunc[y][x] = true
            }
        }

        fun drawFinder(cx: Int, cy: Int) {
            for (dy in -4..4) {
                for (dx in -4..4) {
                    val x = cx + dx
                    val y = cy + dy
                    if (x !in 0 until dim || y !in 0 until dim) continue
                    val dist = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                    setModule(x, y, dist != 2 && dist != 4, true)
                }
            }
        }
        drawFinder(3, 3)
        drawFinder(dim - 4, 3)
        drawFinder(3, dim - 4)

        // Alignment pattern for V2..V5
        if (version >= 2) {
            val pos = dim - 7
            for (dy in -2..2) {
                for (dx in -2..2) {
                    val dist = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                    setModule(pos + dx, pos + dy, dist != 1, true)
                }
            }
        }

        // Timing patterns
        for (i in 8 until dim - 8) {
            setModule(i, 6, i % 2 == 0, true)
            setModule(6, i, i % 2 == 0, true)
        }
        // Dark module
        setModule(8, dim - 8, true, true)
        // Reserve format info
        for (i in 0..8) {
            if (!isFunc[8][i]) setModule(i, 8, false, true)
            if (!isFunc[i][8]) setModule(8, i, false, true)
        }
        for (i in dim - 8 until dim) {
            if (!isFunc[8][i]) setModule(i, 8, false, true)
            if (!isFunc[i][8]) setModule(8, i, false, true)
        }

        // Zig-zag data placement
        val allBits = IntArray(allCw.size * 8) { idx ->
            (allCw[idx / 8] ushr (7 - (idx % 8))) and 1
        }
        var bitIdx = 0
        var dirUp = true
        var col = dim - 1
        while (col > 0) {
            if (col == 6) col--
            for (step in 0 until dim) {
                val y = if (dirUp) (dim - 1 - step) else step
                for (dc in 0..1) {
                    val x = col - dc
                    if (!isFunc[y][x]) {
                        val b = if (bitIdx < allBits.size) allBits[bitIdx++] else 0
                        matrix[y][x] = b
                    }
                }
            }
            dirUp = !dirUp
            col -= 2
        }

        // Apply Mask 0: (y + x) % 2 == 0
        for (y in 0 until dim) {
            for (x in 0 until dim) {
                if (!isFunc[y][x] && (y + x) % 2 == 0) {
                    matrix[y][x] = matrix[y][x] xor 1
                }
            }
        }

        // Format info for EC L (01) + Mask 0 (000) -> 15-bit BCH: 111011111000100
        val fmtBits = 0b111011111000100
        for (i in 0..5) setModule(8, i, ((fmtBits ushr (14 - i)) and 1) == 1, true)
        setModule(8, 7, ((fmtBits ushr 8) and 1) == 1, true)
        setModule(8, 8, ((fmtBits ushr 7) and 1) == 1, true)
        setModule(7, 8, ((fmtBits ushr 6) and 1) == 1, true)
        for (i in 9..14) setModule(14 - i, 8, ((fmtBits ushr (14 - i)) and 1) == 1, true)

        for (i in 0..7) setModule(dim - 1 - i, 8, ((fmtBits ushr i) and 1) == 1, true)
        for (i in 8..14) setModule(8, dim - 15 + i, ((fmtBits ushr i) and 1) == 1, true)

        val quiet = 2
        val total = dim + quiet * 2
        val scale = maxOf(2, sizePx / total)
        val outSize = total * scale
        val bmp = Bitmap.createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        val paint = Paint().apply { color = Color.BLACK; style = Paint.Style.FILL }
        for (y in 0 until dim) {
            for (x in 0 until dim) {
                if (matrix[y][x] == 1) {
                    val px = ((x + quiet) * scale).toFloat()
                    val py = ((y + quiet) * scale).toFloat()
                    canvas.drawRect(px, py, px + scale, py + scale, paint)
                }
            }
        }
        return bmp
    }

    private fun reedSolomonEcc(data: IntArray, eccLen: Int): IntArray {
        val gfExp = IntArray(512)
        val gfLog = IntArray(256)
        var x = 1
        for (i in 0 until 255) {
            gfExp[i] = x
            gfLog[x] = i
            x = x shl 1
            if (x and 0x100 != 0) x = x xor 0x11D
        }
        for (i in 255 until 512) gfExp[i] = gfExp[i - 255]

        fun gfMul(a: Int, b: Int): Int {
            if (a == 0 || b == 0) return 0
            return gfExp[gfLog[a] + gfLog[b]]
        }

        // Generator polynomial
        var gen = intArrayOf(1)
        for (i in 0 until eccLen) {
            val next = IntArray(gen.size + 1)
            val root = gfExp[i]
            for (j in gen.indices) {
                next[j] = next[j] xor gen[j]
                next[j + 1] = next[j + 1] xor gfMul(gen[j], root)
            }
            gen = next
        }

        val rem = IntArray(data.size + eccLen)
        data.copyInto(rem)
        for (i in data.indices) {
            val coef = rem[i]
            if (coef != 0) {
                for (j in 1 until gen.size) {
                    rem[i + j] = rem[i + j] xor gfMul(gen[j], coef)
                }
            }
        }
        return rem.copyOfRange(data.size, rem.size)
    }
}
