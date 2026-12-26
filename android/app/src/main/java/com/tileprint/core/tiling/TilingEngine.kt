package com.tileprint.core.tiling

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

enum class TilingMode {
    STRIP_1D,
    GRID_2D
}

enum class PaperTarget(val label: String, val widthMm: Double, val heightMm: Double) {
    A7("A7 (74×105mm)", 74.0, 105.0),
    A6("A6 (105×148mm)", 105.0, 148.0),
    A5("A5 (148×210mm)", 148.0, 210.0),
    A4("A4 (210×297mm)", 210.0, 297.0),
    A3("A3 (297×420mm)", 297.0, 420.0),
    POSTER_2X("Poster (300×400mm)", 300.0, 400.0),
    CUSTOM("Custom", 210.0, 297.0)
}

data class TileSpec(
    val row: Int,
    val col: Int,
    val label: String,
    val srcX: Int,
    val srcY: Int,
    val srcW: Int,
    val srcH: Int
)

data class TilingPlan(
    val rotated: Boolean,
    val targetWidthDots: Int,
    val targetHeightDots: Int,
    val cols: Int,
    val rows: Int,
    val overlapDots: Int,
    val tiles: List<TileSpec>
)

data class TilingOptions(
    val printableWidthDots: Int = 384,
    val overlapMm: Double = 4.0,
    val mode: TilingMode = TilingMode.STRIP_1D,
    val tileHeightMm: Double = 150.0,
    val autoOrientation: Boolean = true,
    val cropMarks: Boolean = true,
    val crosshairs: Boolean = true,
    val miniMapHeader: Boolean = true,
    val duplicateOverlapContent: Boolean = true
)

/**
 * 1:1 Physical Auto-Tiling Engine (203.2 DPI = 8.0 dots/mm).
 * Strictly aligned with spec/tiling_math_cases.json.
 */
object TilingEngine {
    const val DOTS_PER_MM = 8.0
    const val HEADER_HEIGHT_DOTS = 64

    fun computePlan(
        sourceWidthMm: Double,
        sourceHeightMm: Double,
        printableWidthDots: Int,
        overlapMm: Double,
        mode: TilingMode,
        tileHeightMm: Double,
        autoOrientation: Boolean
    ): TilingPlan {
        val rawW = (sourceWidthMm * DOTS_PER_MM).roundToInt().coerceAtLeast(1)
        val rawH = (sourceHeightMm * DOTS_PER_MM).roundToInt().coerceAtLeast(1)
        val overlapDots = (overlapMm * DOTS_PER_MM).roundToInt().coerceIn(0, printableWidthDots - 16)

        val normalPlan = computeForDimensions(rawW, rawH, printableWidthDots, overlapDots, mode, tileHeightMm, rotated = false)
        if (!autoOrientation || rawW == rawH) return normalPlan

        val rotatedPlan = computeForDimensions(rawH, rawW, printableWidthDots, overlapDots, mode, tileHeightMm, rotated = true)
        return if (rotatedPlan.tiles.size < normalPlan.tiles.size) rotatedPlan else normalPlan
    }

    private fun computeForDimensions(
        targetW: Int,
        targetH: Int,
        printableWidthDots: Int,
        overlapDots: Int,
        mode: TilingMode,
        tileHeightMm: Double,
        rotated: Boolean
    ): TilingPlan {
        val stepX = (printableWidthDots - overlapDots).coerceAtLeast(1)
        val cols = if (targetW <= printableWidthDots) {
            1
        } else {
            1 + ceil((targetW - printableWidthDots).toDouble() / stepX).toInt()
        }

        val tileH = if (mode == TilingMode.STRIP_1D) {
            targetH
        } else {
            (tileHeightMm * DOTS_PER_MM).roundToInt().coerceAtLeast(64)
        }
        val stepY = (tileH - overlapDots).coerceAtLeast(1)
        val rows = if (mode == TilingMode.STRIP_1D || targetH <= tileH) {
            1
        } else {
            1 + ceil((targetH - tileH).toDouble() / stepY).toInt()
        }

        val tiles = ArrayList<TileSpec>(rows * cols)
        for (r in 0 until rows) {
            val srcY = r * stepY
            val srcH = min(tileH, targetH - srcY).coerceAtLeast(1)
            for (c in 0 until cols) {
                val srcX = c * stepX
                val srcW = min(printableWidthDots, targetW - srcX).coerceAtLeast(1)
                val label = if (mode == TilingMode.STRIP_1D) "S${c + 1}" else "R${r + 1}-C${c + 1}"
                tiles.add(TileSpec(r, c, label, srcX, srcY, srcW, srcH))
            }
        }
        return TilingPlan(rotated, targetW, targetH, cols, rows, overlapDots, tiles)
    }

    /**
     * Scales source bitmap to exact targetWidthDots x targetHeightDots (preserving 1:1 physical scale),
     * rotating 90 degrees if plan.rotated == true.
     */
    fun prepareTargetBitmap(source: Bitmap, plan: TilingPlan): Bitmap {
        val oriented = if (plan.rotated) {
            val m = Matrix().apply { postRotate(90f) }
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, m, true)
        } else {
            source
        }
        return if (oriented.width == plan.targetWidthDots && oriented.height == plan.targetHeightDots) {
            oriented
        } else {
            Bitmap.createScaledBitmap(oriented, plan.targetWidthDots, plan.targetHeightDots, true)
        }
    }

    /**
     * Memory-efficient tile renderer that crops & scales directly from source Bitmap
     * into the 384/576-dot tile canvas without allocating a full-poster intermediate Bitmap.
     */
    fun renderTileBitmapFromSource(
        source: Bitmap,
        plan: TilingPlan,
        tile: TileSpec,
        options: TilingOptions
    ): Bitmap {
        val oriented = if (plan.rotated) {
            val m = Matrix().apply { postRotate(90f) }
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, m, true)
        } else {
            source
        }

        val headerH = if (options.miniMapHeader) HEADER_HEIGHT_DOTS else 0
        val outW = options.printableWidthDots
        val outH = headerH + tile.srcH

        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.RGB_565)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)

        // Map tile (srcX, srcY, srcW, srcH) in targetDots space back to oriented bitmap coordinates
        val scaleX = oriented.width.toFloat() / plan.targetWidthDots.toFloat()
        val scaleY = oriented.height.toFloat() / plan.targetHeightDots.toFloat()
        val srcRect = android.graphics.Rect(
            (tile.srcX * scaleX).roundToInt().coerceIn(0, oriented.width),
            (tile.srcY * scaleY).roundToInt().coerceIn(0, oriented.height),
            ((tile.srcX + tile.srcW) * scaleX).roundToInt().coerceIn(0, oriented.width),
            ((tile.srcY + tile.srcH) * scaleY).roundToInt().coerceIn(0, oriented.height)
        )
        val dstRect = android.graphics.Rect(0, headerH, tile.srcW, headerH + tile.srcH)
        canvas.drawBitmap(oriented, srcRect, dstRect, null)
        if (oriented !== source) oriented.recycle()

        drawTileOverlays(canvas, outW, headerH, plan, tile, options)
        return out
    }

    /**
     * Renders a single tile bitmap at exact printableWidthDots width,
     * with optional mini-map header banner, crop marks, and alignment crosshairs.
     */
    fun renderTileBitmap(
        targetBitmap: Bitmap,
        plan: TilingPlan,
        tile: TileSpec,
        options: TilingOptions
    ): Bitmap {
        val headerH = if (options.miniMapHeader) HEADER_HEIGHT_DOTS else 0
        val outW = options.printableWidthDots
        val outH = headerH + tile.srcH

        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)

        // 1. Copy 1:1 content slice
        val slice = Bitmap.createBitmap(targetBitmap, tile.srcX, tile.srcY, tile.srcW, tile.srcH)
        canvas.drawBitmap(slice, 0f, headerH.toFloat(), null)
        slice.recycle()

        drawTileOverlays(canvas, outW, headerH, plan, tile, options)
        return out
    }

    private fun drawTileOverlays(
        canvas: Canvas,
        outW: Int,
        headerH: Int,
        plan: TilingPlan,
        tile: TileSpec,
        options: TilingOptions
    ) {

        val linePaint = Paint().apply {
            color = Color.BLACK
            strokeWidth = 2f
            style = Paint.Style.STROKE
        }
        val fillPaint = Paint().apply {
            color = Color.BLACK
            style = Paint.Style.FILL
        }

        // 2. Mini-Map Header Banner (outside content area, so 1:1 scale is untouched)
        if (options.miniMapHeader) {
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 22f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            }
            canvas.drawText("PRINTILE ${tile.label} (${plan.rows}x${plan.cols})", 8f, 26f, textPaint)
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 16f
                typeface = Typeface.MONOSPACE
            }
            canvas.drawText("Overlap: ${options.overlapMm.toInt()}mm | 1:1", 8f, 48f, subPaint)

            // Mini-map grid on right side of header
            val mapRight = outW - 8f
            val mapH = 44f
            val mapW = (mapH * plan.cols.toFloat() / plan.rows.toFloat()).coerceIn(24f, 110f)
            val mapLeft = mapRight - mapW
            val mapTop = 8f
            val cellW = mapW / plan.cols
            val cellH = mapH / plan.rows
            for (r in 0 until plan.rows) {
                for (c in 0 until plan.cols) {
                    val cx = mapLeft + c * cellW
                    val cy = mapTop + r * cellH
                    if (r == tile.row && c == tile.col) {
                        canvas.drawRect(cx, cy, cx + cellW, cy + cellH, fillPaint)
                    } else {
                        canvas.drawRect(cx, cy, cx + cellW, cy + cellH, linePaint)
                    }
                }
            }
            // Separator line between header and content
            canvas.drawLine(0f, headerH - 2f, outW.toFloat(), headerH - 2f, linePaint)
        }

        // 3. Crop marks at content corners & overlap boundaries
        if (options.cropMarks) {
            val topY = headerH.toFloat()
            val botY = (headerH + tile.srcH - 1).toFloat()
            val rightX = (tile.srcW - 1).toFloat()
            val tick = 14f
            // Top-left & top-right
            canvas.drawLine(0f, topY, tick, topY, linePaint)
            canvas.drawLine(0f, topY, 0f, topY + tick, linePaint)
            canvas.drawLine(rightX - tick, topY, rightX, topY, linePaint)
            canvas.drawLine(rightX, topY, rightX, topY + tick, linePaint)
            // Bottom-left & bottom-right
            canvas.drawLine(0f, botY, tick, botY, linePaint)
            canvas.drawLine(0f, botY - tick, 0f, botY, linePaint)
            canvas.drawLine(rightX - tick, botY, rightX, botY, linePaint)
            canvas.drawLine(rightX, botY - tick, rightX, botY, linePaint)

            // Overlap cut-guide ticks
            if (tile.col > 0 && plan.overlapDots > 0) {
                val ox = plan.overlapDots.toFloat()
                canvas.drawLine(ox, topY, ox, topY + 18f, linePaint)
                canvas.drawLine(ox, botY - 18f, ox, botY, linePaint)
            }
        }

        // 4. Alignment crosshairs on overlap seam
        if (options.crosshairs && tile.srcH > 80) {
            val cy = headerH + tile.srcH / 2f
            if (tile.col > 0 && plan.overlapDots >= 16) {
                val cx = plan.overlapDots / 2f
                drawCrosshair(canvas, cx, cy, 8f, linePaint)
            }
            if (tile.col < plan.cols - 1 && plan.overlapDots >= 16) {
                val cx = tile.srcW - plan.overlapDots / 2f
                drawCrosshair(canvas, cx, cy, 8f, linePaint)
            }
        }
    }

    private fun drawCrosshair(canvas: Canvas, cx: Float, cy: Float, r: Float, paint: Paint) {
        canvas.drawCircle(cx, cy, r, paint)
        canvas.drawLine(cx - r - 4f, cy, cx + r + 4f, cy, paint)
        canvas.drawLine(cx, cy - r - 4f, cx, cy + r + 4f, paint)
    }
}
