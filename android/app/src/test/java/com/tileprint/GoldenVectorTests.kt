package com.tileprint

import com.tileprint.core.escpos.EscPosEncoder
import com.tileprint.core.tiling.TilingEngine
import com.tileprint.core.tiling.TilingMode
import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File

class GoldenVectorTests {

    private fun findSpecFile(name: String): File {
        val candidates = listOf(
            File("../spec/$name"),
            File("../../spec/$name"),
            File("spec/$name")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not find spec/$name from ${File(".").absolutePath}")
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02X".format(it) }

    @Test
    fun `escpos golden vectors match byte-for-byte`() {
        val json = JSONObject(findSpecFile("escpos_golden_vectors.json").readText())
        val vectors = json.getJSONArray("vectors")
        for (i in 0 until vectors.length()) {
            val v = vectors.getJSONObject(i)
            val id = v.getString("id")
            val w = v.getInt("width")
            val h = v.getInt("height")
            val maxBand = v.getInt("maxBandHeight")
            val init = v.getBoolean("initPrinter")
            val feed = v.getInt("feedLines")
            val cut = v.getBoolean("cut")
            val pxArr = v.getJSONArray("pixels")
            val pixels = BooleanArray(pxArr.length()) { idx -> pxArr.getInt(idx) == 1 }
            val expectedHex = v.getString("expectedHex").uppercase()

            val actual = EscPosEncoder.encodeRaster(pixels, w, h, maxBand, init, feed, cut).toHex()
            assertEquals(expectedHex, actual, "Mismatch on ESC/POS golden vector: $id")
        }
    }

    @Test
    fun `escpos mtu chunking vectors match`() {
        val json = JSONObject(findSpecFile("escpos_golden_vectors.json").readText())
        val chunking = json.getJSONArray("chunkingVectors")
        for (i in 0 until chunking.length()) {
            val c = chunking.getJSONObject(i)
            val id = c.getString("id")
            val total = c.getInt("totalBytes")
            val mtu = c.getInt("mtu")
            val expSizesArr = c.getJSONArray("expectedChunkSizes")
            val expectedSizes = List(expSizesArr.length()) { expSizesArr.getInt(it) }

            val payload = ByteArray(total) { (it % 251).toByte() }
            val chunks = EscPosEncoder.chunk(payload, mtu)
            assertEquals(expectedSizes, chunks.map { it.size }, "Chunk sizes mismatch on $id")
            assertEquals(payload.toList(), chunks.flatMap { it.toList() }, "Reassembled payload mismatch on $id")
        }
    }

    @Test
    fun `tiling math cases match exact coordinates and counts`() {
        val json = JSONObject(findSpecFile("tiling_math_cases.json").readText())
        val cases = json.getJSONArray("cases")
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val id = c.getString("id")
            val plan = TilingEngine.computePlan(
                sourceWidthMm = c.getDouble("sourceWidthMm"),
                sourceHeightMm = c.getDouble("sourceHeightMm"),
                printableWidthDots = c.getInt("printableWidthDots"),
                overlapMm = c.getDouble("overlapMm"),
                mode = TilingMode.valueOf(c.getString("mode")),
                tileHeightMm = c.getDouble("tileHeightMm"),
                autoOrientation = c.getBoolean("autoOrientation")
            )

            assertEquals(c.getBoolean("expectedRotated"), plan.rotated, "$id: rotated")
            assertEquals(c.getInt("expectedCols"), plan.cols, "$id: cols")
            assertEquals(c.getInt("expectedRows"), plan.rows, "$id: rows")

            val expTiles = c.getJSONArray("expectedTiles")
            for (t in 0 until expTiles.length()) {
                val et = expTiles.getJSONObject(t)
                val row = et.getInt("row")
                val col = et.getInt("col")
                val actualTile = plan.tiles.first { it.row == row && it.col == col }
                assertEquals(et.getString("label"), actualTile.label, "$id tile ($row,$col) label")
                assertEquals(et.getInt("srcX"), actualTile.srcX, "$id tile ($row,$col) srcX")
                assertEquals(et.getInt("srcY"), actualTile.srcY, "$id tile ($row,$col) srcY")
                assertEquals(et.getInt("srcW"), actualTile.srcW, "$id tile ($row,$col) srcW")
                assertEquals(et.getInt("srcH"), actualTile.srcH, "$id tile ($row,$col) srcH")
            }
        }
    }
}
