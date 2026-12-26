package com.tileprint

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TilePrintE2ETests {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private lateinit var device: UiDevice

    @Before
    fun dismissSystemDialogs() {
        device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val waitBtn = device.findObject(By.text("Wait"))
        if (waitBtn != null) {
            waitBtn.click()
            Thread.sleep(500)
        }
    }

    private fun waitForTag(tag: String, timeoutMs: Long = 20_000L) {
        rule.waitUntil(timeoutMs) {
            rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun activateTcpPrinter2() {
        waitForTag("nav_printers")
        rule.onNodeWithTag("nav_printers").performClick()
        waitForTag("test_print_2")
        if (rule.onAllNodesWithTag("select_printer_2").fetchSemanticsNodes().isNotEmpty()) {
            rule.onNodeWithTag("select_printer_2").performClick()
            // Wait until Room DB updates and select_printer_2 disappears
            rule.waitUntil(10_000L) {
                rule.onAllNodesWithTag("select_printer_2").fetchSemanticsNodes().isEmpty()
            }
        }
    }

    private fun scrollTilingTo(tag: String) {
        rule.onNodeWithTag("tiling_list").performScrollToNode(hasTestTag(tag))
        waitForTag(tag)
    }

    private fun scrollReceiptTo(tag: String) {
        rule.onNodeWithTag("receipt_list").performScrollToNode(hasTestTag(tag))
        waitForTag(tag)
    }

    @Test
    fun e2e01_printerSetupAndTestPrint() {
        waitForTag("nav_printers")
        rule.onNodeWithTag("nav_printers").performClick()
        waitForTag("add_printer_fab")

        // Add TCP Printer 127.0.0.1:9100
        rule.onNodeWithTag("add_printer_fab").performClick()
        waitForTag("confirm_add_printer")
        rule.onNodeWithTag("confirm_add_printer").performClick()
        rule.waitForIdle()
        Thread.sleep(600)

        // Test print on TCP Mock (id 2)
        waitForTag("test_print_2")
        rule.onNodeWithTag("test_print_2").performClick()
        Thread.sleep(1500)

        // Test print on Virtual Mock 58mm (id 1) and view Roll
        rule.onNodeWithTag("test_print_1").performClick()
        Thread.sleep(1000)

        rule.onNodeWithTag("nav_roll").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Virtual Paper Roll").assertIsDisplayed()
        Thread.sleep(800)
    }

    @Test
    fun e2e02_autoTilingStripModeA4On58mm() {
        activateTcpPrinter2()

        // Open Tiling Studio & load A4 chart
        rule.onNodeWithTag("nav_tiling").performClick()
        waitForTag("btn_load_a4_chart")
        rule.onNodeWithTag("btn_load_a4_chart").performClick()
        Thread.sleep(2000)

        scrollTilingTo("tile_cell_S1")

        // Start Guided Print Queue (5 strips)
        scrollTilingTo("btn_guided_print")
        rule.onNodeWithTag("btn_guided_print").performClick()
        waitForTag("btn_guided_print_next")

        for (step in 1..5) {
            // Wait until "Print S{step}" is visible & enabled (previous strip finished)
            rule.waitUntil(60_000L) {
                rule.onAllNodesWithText("Print S$step").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag("btn_guided_print_next").performClick()
            Thread.sleep(500)
        }
        // Wait for dialog to close after S5 finishes printing
        rule.waitUntil(60_000L) {
            rule.onAllNodesWithTag("btn_guided_print_next").fetchSemanticsNodes().isEmpty()
        }
        Thread.sleep(800)
    }

    @Test
    fun e2e03_autoTilingGridModeSelectiveReprint() {
        activateTcpPrinter2()

        rule.onNodeWithTag("nav_tiling").performClick()
        waitForTag("btn_load_a4_chart")
        rule.onNodeWithTag("btn_load_a4_chart").performClick()
        Thread.sleep(1800)

        // Switch to Grid Mode (2D)
        scrollTilingTo("chip_mode_grid")
        rule.onNodeWithTag("chip_mode_grid").performClick()
        Thread.sleep(600)

        // Tap R1-C2 and trigger Selective Reprint
        scrollTilingTo("tile_cell_R1-C2")
        rule.onNodeWithTag("tile_cell_R1-C2").performClick()
        Thread.sleep(600)

        scrollTilingTo("btn_reprint_selected")
        rule.onNodeWithTag("btn_reprint_selected").performClick()
        Thread.sleep(1500)
    }

    @Test
    fun e2e04_pdfImportAndDitheringComparison() {
        activateTcpPrinter2()

        rule.onNodeWithTag("nav_tiling").performClick()
        waitForTag("btn_load_test_pdf")
        rule.onNodeWithTag("btn_load_test_pdf").performClick()
        waitForTag("btn_pdf_next", timeoutMs = 20_000L)

        // Select Page 2
        rule.onNodeWithTag("btn_pdf_next").performClick()
        Thread.sleep(1200)

        // Toggle between Threshold, Atkinson, and Floyd-Steinberg
        scrollTilingTo("chip_dither_THRESHOLD")
        rule.onNodeWithTag("chip_dither_THRESHOLD").performClick()
        Thread.sleep(700)
        rule.onNodeWithTag("chip_dither_ATKINSON").performClick()
        Thread.sleep(700)
        rule.onNodeWithTag("chip_dither_FLOYD_STEINBERG").performClick()
        Thread.sleep(700)

        // Print Page 2 to TCP Mock Printer
        scrollTilingTo("btn_reprint_selected")
        rule.onNodeWithTag("btn_reprint_selected").performClick()
        Thread.sleep(1500)
    }

    @Test
    fun e2e05_thermerReceiptBuilderVietnameseQrBarcode() {
        activateTcpPrinter2()

        rule.onNodeWithTag("nav_receipt").performClick()
        scrollReceiptTo("btn_save_template")

        // Save Template
        rule.onNodeWithTag("btn_save_template").performClick()
        waitForTag("confirm_save_template")
        rule.onNodeWithTag("confirm_save_template").performClick()
        Thread.sleep(600)

        // Load Template
        scrollReceiptTo("btn_load_template")
        rule.onNodeWithTag("btn_load_template").performClick()
        rule.waitUntil(10_000L) {
            rule.onAllNodesWithText("Cafe VN Receipt").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onAllNodesWithText("Cafe VN Receipt").onFirst().performClick()
        Thread.sleep(600)

        // Print Receipt
        scrollReceiptTo("btn_print_receipt")
        rule.onNodeWithTag("btn_print_receipt").performClick()
        Thread.sleep(1500)
    }
}
