package com.tileprint.core.imaging

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ReceiptBlockType {
    HEADER,
    TEXT,
    TWO_COLUMN,
    DATETIME,
    QR_CODE,
    BARCODE_128,
    DIVIDER
}

data class ReceiptBlock(
    val id: String,
    val type: ReceiptBlockType,
    val primaryText: String = "",
    val secondaryText: String = "",
    val bold: Boolean = false,
    val centered: Boolean = false
)

/**
 * Thermer-style block-based receipt renderer.
 * Renders full Unicode (including Vietnamese diacritics) via Android StaticLayout into
 * a crisp thermal-width Bitmap (384 or 576 dots), then binarizes to 1-bit ESC/POS.
 */
object ReceiptRenderer {

    fun expandShortcodes(text: String, now: Date = Date()): String {
        val dateStr = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(now)
        val timeStr = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(now)
        return text
            .replace("{{DATE}}", dateStr)
            .replace("{{TIME}}", timeStr)
            .replace("{{DATETIME}}", "$dateStr $timeStr")
    }

    fun renderToBitmap(blocks: List<ReceiptBlock>, widthDots: Int = 384): Bitmap {
        val pad = 10
        val contentW = (widthDots - pad * 2).coerceAtLeast(100)

        // First pass: measure total height
        data class MeasuredBlock(val block: ReceiptBlock, val height: Int, val extraBitmap: Bitmap? = null, val layout: StaticLayout? = null)
        val measured = ArrayList<MeasuredBlock>(blocks.size)
        var totalHeight = pad

        for (b in blocks) {
            when (b.type) {
                ReceiptBlockType.HEADER, ReceiptBlockType.TEXT, ReceiptBlockType.DATETIME -> {
                    val raw = if (b.type == ReceiptBlockType.DATETIME && b.primaryText.isBlank()) {
                        "Ngày: {{DATE}} — {{TIME}}"
                    } else {
                        b.primaryText
                    }
                    val txt = expandShortcodes(raw)
                    val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.BLACK
                        textSize = if (b.type == ReceiptBlockType.HEADER) 30f else 22f
                        typeface = Typeface.create(
                            Typeface.SANS_SERIF,
                            if (b.bold || b.type == ReceiptBlockType.HEADER) Typeface.BOLD else Typeface.NORMAL
                        )
                    }
                    val align = if (b.centered || b.type == ReceiptBlockType.HEADER) {
                        Layout.Alignment.ALIGN_CENTER
                    } else {
                        Layout.Alignment.ALIGN_NORMAL
                    }
                    val sl = StaticLayout.Builder.obtain(txt, 0, txt.length, tp, contentW)
                        .setAlignment(align)
                        .setLineSpacing(2f, 1.0f)
                        .build()
                    val h = sl.height + 10
                    measured.add(MeasuredBlock(b, h, layout = sl))
                    totalHeight += h
                }
                ReceiptBlockType.TWO_COLUMN -> {
                    val h = 34
                    measured.add(MeasuredBlock(b, h))
                    totalHeight += h
                }
                ReceiptBlockType.DIVIDER -> {
                    val h = 16
                    measured.add(MeasuredBlock(b, h))
                    totalHeight += h
                }
                ReceiptBlockType.QR_CODE -> {
                    val qrSize = minOf(200, contentW)
                    val qrBmp = BarcodeGenerator.generateQrCode(expandShortcodes(b.primaryText.ifBlank { "https://printile.local" }), qrSize)
                    val h = qrBmp.height + 16
                    measured.add(MeasuredBlock(b, h, extraBitmap = qrBmp))
                    totalHeight += h
                }
                ReceiptBlockType.BARCODE_128 -> {
                    val barBmp = BarcodeGenerator.generateCode128(expandShortcodes(b.primaryText.ifBlank { "PRINTILE-001" }), contentW, 76)
                    val h = barBmp.height + 28
                    measured.add(MeasuredBlock(b, h, extraBitmap = barBmp))
                    totalHeight += h
                }
            }
        }
        totalHeight += pad * 2

        val bmp = Bitmap.createBitmap(widthDots, totalHeight.coerceAtLeast(64), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
        var y = pad.toFloat()

        for (m in measured) {
            val b = m.block
            when (b.type) {
                ReceiptBlockType.HEADER, ReceiptBlockType.TEXT, ReceiptBlockType.DATETIME -> {
                    canvas.save()
                    canvas.translate(pad.toFloat(), y)
                    m.layout?.draw(canvas)
                    canvas.restore()
                }
                ReceiptBlockType.TWO_COLUMN -> {
                    val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.BLACK
                        textSize = 21f
                        typeface = Typeface.create(Typeface.SANS_SERIF, if (b.bold) Typeface.BOLD else Typeface.NORMAL)
                    }
                    val leftTxt = expandShortcodes(b.primaryText)
                    val rightTxt = expandShortcodes(b.secondaryText)
                    canvas.drawText(leftTxt, pad.toFloat(), y + 24f, tp)
                    val rw = tp.measureText(rightTxt)
                    canvas.drawText(rightTxt, widthDots - pad - rw, y + 24f, tp)
                }
                ReceiptBlockType.DIVIDER -> {
                    paint.strokeWidth = 2f
                    canvas.drawLine(pad.toFloat(), y + 8f, (widthDots - pad).toFloat(), y + 8f, paint)
                }
                ReceiptBlockType.QR_CODE -> {
                    m.extraBitmap?.let { qr ->
                        val left = (widthDots - qr.width) / 2f
                        canvas.drawBitmap(qr, left, y + 6f, null)
                    }
                }
                ReceiptBlockType.BARCODE_128 -> {
                    m.extraBitmap?.let { bar ->
                        val left = (widthDots - bar.width) / 2f
                        canvas.drawBitmap(bar, left, y + 2f, null)
                        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = Color.BLACK
                            textSize = 16f
                            textAlign = Paint.Align.CENTER
                            typeface = Typeface.MONOSPACE
                        }
                        canvas.drawText(expandShortcodes(b.primaryText), widthDots / 2f, y + bar.height + 18f, labelPaint)
                    }
                }
            }
            y += m.height
        }
        return bmp
    }
}
