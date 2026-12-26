package com.tileprint.core.escpos

import java.io.ByteArrayOutputStream
import kotlin.math.min

/**
 * Pure Kotlin ESC/POS GS v 0 raster encoder and MTU-aware chunker.
 * 100% aligned with spec/escpos_golden_vectors.json.
 */
object EscPosEncoder {

    private val CMD_INIT = byteArrayOf(0x1B, 0x40)
    private val CMD_CUT_PARTIAL = byteArrayOf(0x1D, 0x56, 0x42, 0x00)

    /**
     * Encodes a 1-bit pixel array (true = black dot, false = white dot) into ESC/POS GS v 0 bands.
     */
    fun encodeRaster(
        pixels: BooleanArray,
        width: Int,
        height: Int,
        maxBandHeight: Int = 256,
        initPrinter: Boolean = true,
        feedLines: Int = 3,
        cut: Boolean = false
    ): ByteArray {
        require(width > 0 && height > 0) { "Width and height must be positive" }
        require(pixels.size == width * height) { "Pixel buffer size ${pixels.size} != ${width * height}" }
        require(maxBandHeight > 0) { "maxBandHeight must be positive" }

        val widthBytes = (width + 7) / 8
        val xL = (widthBytes and 0xFF).toByte()
        val xH = ((widthBytes shr 8) and 0xFF).toByte()

        val out = ByteArrayOutputStream(widthBytes * height + 64)
        if (initPrinter) {
            out.write(CMD_INIT)
        }

        var yStart = 0
        while (yStart < height) {
            val bandHeight = min(maxBandHeight, height - yStart)
            val yL = (bandHeight and 0xFF).toByte()
            val yH = ((bandHeight shr 8) and 0xFF).toByte()

            // GS v 0 m xL xH yL yH
            out.write(0x1D)
            out.write(0x76)
            out.write(0x30)
            out.write(0x00) // m = 0 (normal 203 DPI)
            out.write(xL.toInt())
            out.write(xH.toInt())
            out.write(yL.toInt())
            out.write(yH.toInt())

            val rowBuf = ByteArray(widthBytes)
            for (dy in 0 until bandHeight) {
                rowBuf.fill(0)
                val rowOffset = (yStart + dy) * width
                for (x in 0 until width) {
                    if (pixels[rowOffset + x]) {
                        val byteIdx = x ushr 3
                        val bitMask = 1 shl (7 - (x and 7))
                        rowBuf[byteIdx] = (rowBuf[byteIdx].toInt() or bitMask).toByte()
                    }
                }
                out.write(rowBuf)
            }
            yStart += bandHeight
        }

        if (feedLines > 0) {
            out.write(0x1B)
            out.write(0x64)
            out.write(feedLines.coerceIn(0, 255))
        }

        if (cut) {
            out.write(CMD_CUT_PARTIAL)
        }

        return out.toByteArray()
    }

    /**
     * Splits an ESC/POS byte stream into MTU-sized chunks for BLE GATT or USB bulk transfers.
     */
    fun chunk(data: ByteArray, mtu: Int): List<ByteArray> {
        require(mtu > 0) { "MTU must be positive" }
        if (data.isEmpty()) return emptyList()
        val result = ArrayList<ByteArray>((data.size + mtu - 1) / mtu)
        var offset = 0
        while (offset < data.size) {
            val end = min(offset + mtu, data.size)
            result.add(data.copyOfRange(offset, end))
            offset = end
        }
        return result
    }
}
