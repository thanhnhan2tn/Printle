package com.tileprint.core.transport

import android.graphics.Bitmap
import android.graphics.Color
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class VirtualPrintJob(
    val id: Long,
    val timestampMs: Long,
    val widthDots: Int,
    val heightDots: Int,
    val totalBytes: Int,
    val bitmap: Bitmap
)

object VirtualRollStore {
    private val _jobs = MutableStateFlow<List<VirtualPrintJob>>(emptyList())
    val jobs: StateFlow<List<VirtualPrintJob>> = _jobs.asStateFlow()

    fun addJob(job: VirtualPrintJob) {
        _jobs.value = listOf(job) + _jobs.value
    }

    fun clear() {
        _jobs.value = emptyList()
    }
}

/**
 * In-memory Virtual Mock Printer that decodes raw ESC/POS GS v 0 byte streams
 * back into crisp 1-bit Bitmaps for the MockPreviewScreen.
 */
class VirtualMockTransport(
    private val onJobDecoded: (VirtualPrintJob) -> Unit = { VirtualRollStore.addJob(it) }
) : PrinterTransport {

    override var isConnected: Boolean = false
        private set

    override suspend fun connect() {
        isConnected = true
    }

    override suspend fun send(data: ByteArray, onProgress: (Float) -> Unit) {
        onProgress(0.5f)
        val bmp = decodeEscPosToBitmap(data)
        if (bmp != null) {
            onJobDecoded(
                VirtualPrintJob(
                    id = System.currentTimeMillis(),
                    timestampMs = System.currentTimeMillis(),
                    widthDots = bmp.width,
                    heightDots = bmp.height,
                    totalBytes = data.size,
                    bitmap = bmp
                )
            )
        }
        onProgress(1.0f)
    }

    override suspend fun disconnect() {
        isConnected = false
    }

    companion object {
        fun decodeEscPosToBitmap(data: ByteArray): Bitmap? {
            data class Band(val widthDots: Int, val heightDots: Int, val offset: Int, val widthBytes: Int)
            val bands = mutableListOf<Band>()
            var i = 0
            val n = data.size
            while (i < n) {
                val b = data[i].toInt() and 0xFF
                if (b == 0x1B && i + 1 < n) {
                    val cmd = data[i + 1].toInt() and 0xFF
                    i += if (cmd == 0x64) 3 else 2
                } else if (b == 0x1D && i + 1 < n) {
                    val cmd = data[i + 1].toInt() and 0xFF
                    if (cmd == 0x76 && i + 7 < n && (data[i + 2].toInt() and 0xFF) == 0x30) {
                        val xL = data[i + 4].toInt() and 0xFF
                        val xH = data[i + 5].toInt() and 0xFF
                        val yL = data[i + 6].toInt() and 0xFF
                        val yH = data[i + 7].toInt() and 0xFF
                        val wBytes = xL + (xH shl 8)
                        val hDots = yL + (yH shl 8)
                        val payloadStart = i + 8
                        val payloadLen = wBytes * hDots
                        if (payloadStart + payloadLen <= n && wBytes > 0 && hDots > 0) {
                            bands.add(Band(wBytes * 8, hDots, payloadStart, wBytes))
                            i = payloadStart + payloadLen
                            continue
                        }
                    }
                    i += 2
                } else {
                    i++
                }
            }
            if (bands.isEmpty()) return null
            val width = bands.maxOf { it.widthDots }
            val height = bands.sumOf { it.heightDots }
            val pixels = IntArray(width * height) { Color.WHITE }
            var yOff = 0
            for (band in bands) {
                for (row in 0 until band.heightDots) {
                    val rowStart = band.offset + row * band.widthBytes
                    val dstRow = (yOff + row) * width
                    for (bx in 0 until band.widthBytes) {
                        val byteVal = data[rowStart + bx].toInt() and 0xFF
                        if (byteVal == 0) continue
                        val baseX = bx * 8
                        for (bit in 0 until 8) {
                            if (((byteVal ushr (7 - bit)) and 1) == 1) {
                                pixels[dstRow + baseX + bit] = Color.BLACK
                            }
                        }
                    }
                }
                yOff += band.heightDots
            }
            return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        }
    }
}
