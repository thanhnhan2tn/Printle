package com.tileprint.data

import android.content.Context
import android.graphics.Bitmap
import com.tileprint.core.escpos.EscPosEncoder
import com.tileprint.core.imaging.DitherAlgorithm
import com.tileprint.core.imaging.DitherEngine
import com.tileprint.core.imaging.ReceiptBlock
import com.tileprint.core.imaging.ReceiptBlockType
import com.tileprint.core.transport.BlePrinterTransport
import com.tileprint.core.transport.PrinterTransport
import com.tileprint.core.transport.SppBluetoothTransport
import com.tileprint.core.transport.TcpPrinterTransport
import com.tileprint.core.transport.TransportType
import com.tileprint.core.transport.UsbOtgPrinterTransport
import com.tileprint.core.transport.VirtualMockTransport
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject

class TilePrintRepository(
    private val context: Context,
    private val db: TilePrintDatabase
) {
    val printers: Flow<List<PrinterProfileEntity>> = db.printerDao().observeAll()
    val templates: Flow<List<ReceiptTemplateEntity>> = db.templateDao().observeAll()
    val history: Flow<List<PrintHistoryEntity>> = db.historyDao().observeRecent()

    suspend fun ensureSeeded() {
        val existing = db.printerDao().getAll()
        if (existing.isEmpty()) {
            db.printerDao().insert(
                PrinterProfileEntity(
                    name = "Virtual Mock 58mm",
                    transportType = TransportType.VIRTUAL_MOCK.name,
                    address = "virtual://roll",
                    paperWidthMm = 58,
                    printableDots = 384,
                    isActive = true
                )
            )
            db.printerDao().insert(
                PrinterProfileEntity(
                    name = "TCP Mock 127.0.0.1:9100 (58mm)",
                    transportType = TransportType.TCP_RAW.name,
                    address = "127.0.0.1:9100",
                    paperWidthMm = 58,
                    printableDots = 384,
                    isActive = false
                )
            )
        }
    }

    suspend fun addPrinter(
        name: String,
        type: TransportType,
        address: String,
        paperWidthMm: Int,
        printableDots: Int,
        makeActive: Boolean = true
    ): Long {
        val id = db.printerDao().insert(
            PrinterProfileEntity(
                name = name,
                transportType = type.name,
                address = address,
                paperWidthMm = paperWidthMm,
                printableDots = printableDots,
                isActive = false
            )
        )
        if (makeActive) {
            db.printerDao().setActive(id)
        }
        return id
    }

    suspend fun setActivePrinter(id: Long) = db.printerDao().setActive(id)

    suspend fun deletePrinter(profile: PrinterProfileEntity) = db.printerDao().delete(profile)

    suspend fun saveTemplate(name: String, blocks: List<ReceiptBlock>) {
        val arr = JSONArray()
        for (b in blocks) {
            arr.put(JSONObject().apply {
                put("id", b.id)
                put("type", b.type.name)
                put("primaryText", b.primaryText)
                put("secondaryText", b.secondaryText)
                put("bold", b.bold)
                put("centered", b.centered)
            })
        }
        db.templateDao().insert(ReceiptTemplateEntity(name = name, blocksJson = arr.toString()))
    }

    fun parseTemplateBlocks(json: String): List<ReceiptBlock> {
        val arr = JSONArray(json)
        val out = ArrayList<ReceiptBlock>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(
                ReceiptBlock(
                    id = o.optString("id", "b_$i"),
                    type = ReceiptBlockType.valueOf(o.getString("type")),
                    primaryText = o.optString("primaryText", ""),
                    secondaryText = o.optString("secondaryText", ""),
                    bold = o.optBoolean("bold", false),
                    centered = o.optBoolean("centered", false)
                )
            )
        }
        return out
    }

    suspend fun printBitmap(
        title: String,
        bitmap: Bitmap,
        printer: PrinterProfileEntity,
        algorithm: DitherAlgorithm = DitherAlgorithm.ATKINSON,
        feedLines: Int = 3,
        cut: Boolean = false,
        onProgress: (Float) -> Unit = {}
    ): Result<Int> {
        return runCatching {
            val scaled = if (bitmap.width == printer.printableDots) {
                bitmap
            } else {
                val h = (bitmap.height.toFloat() * printer.printableDots / bitmap.width).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(bitmap, printer.printableDots, h, true)
            }
            val argb = IntArray(scaled.width * scaled.height)
            scaled.getPixels(argb, 0, scaled.width, 0, 0, scaled.width, scaled.height)
            val w = scaled.width
            val h = scaled.height
            if (scaled !== bitmap) scaled.recycle()
            val bits = DitherEngine.binarize(argb, w, h, algorithm)
            val escpos = EscPosEncoder.encodeRaster(
                pixels = bits,
                width = w,
                height = h,
                maxBandHeight = 256,
                initPrinter = true,
                feedLines = feedLines,
                cut = cut
            )

            val transport = createTransport(printer)
            try {
                transport.connect()
                transport.send(escpos, onProgress)
            } finally {
                transport.disconnect()
            }

            db.historyDao().insert(
                PrintHistoryEntity(
                    title = title,
                    printerName = printer.name,
                    widthDots = scaled.width,
                    heightDots = scaled.height,
                    bytesSent = escpos.size,
                    success = true
                )
            )
            escpos.size
        }.onFailure {
            db.historyDao().insert(
                PrintHistoryEntity(
                    title = "$title (FAILED: ${it.message})",
                    printerName = printer.name,
                    widthDots = bitmap.width,
                    heightDots = bitmap.height,
                    bytesSent = 0,
                    success = false
                )
            )
        }
    }

    private fun createTransport(printer: PrinterProfileEntity): PrinterTransport {
        return when (TransportType.valueOf(printer.transportType)) {
            TransportType.VIRTUAL_MOCK -> VirtualMockTransport()
            TransportType.TCP_RAW -> {
                val parts = printer.address.split(":")
                val host = parts[0].ifBlank { "127.0.0.1" }
                val port = parts.getOrNull(1)?.toIntOrNull() ?: 9100
                TcpPrinterTransport(host, port)
            }
            TransportType.BLUETOOTH_SPP -> SppBluetoothTransport(context, printer.address)
            TransportType.BLUETOOTH_BLE -> BlePrinterTransport(context, printer.address)
            TransportType.USB_OTG -> UsbOtgPrinterTransport(context, printer.address.toIntOrNull() ?: 0)
        }
    }
}
