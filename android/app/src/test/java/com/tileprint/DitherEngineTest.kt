package com.tileprint

import com.tileprint.core.imaging.DitherAlgorithm
import com.tileprint.core.imaging.DitherEngine
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DitherEngineTest {

    @Test
    fun `all four dithering algorithms binarize gradient cleanly`() {
        val w = 32
        val h = 16
        val argb = IntArray(w * h) { idx ->
            val x = idx % w
            val v = (x * 255) / (w - 1)
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }

        for (alg in DitherAlgorithm.entries) {
            val bits = DitherEngine.binarize(argb, w, h, alg)
            assertEquals(w * h, bits.size, "Size mismatch for $alg")
            // Leftmost column is black (0), rightmost is white (255)
            assertTrue(bits[0], "$alg should render pure black at x=0")
            assertTrue(!bits[w - 1], "$alg should render pure white at x=${w - 1}")
        }
    }
}
