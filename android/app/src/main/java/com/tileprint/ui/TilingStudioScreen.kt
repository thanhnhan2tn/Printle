package com.tileprint.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.tileprint.core.imaging.DitherAlgorithm
import com.tileprint.core.tiling.PaperTarget
import com.tileprint.core.tiling.TilingMode
import java.io.File
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TilingStudioScreen(vm: TilePrintViewModel) {
    val state by vm.tilingState.collectAsState()
    var zoomScale by remember { mutableFloatStateOf(1f) }
    val plan = state.plan

    val openDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { vm.importUri(it) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .testTag("tiling_list"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = "Auto-Tiling Studio",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "1:1 physical scale poster & schematic slicing (${state.sourceName})",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Import buttons
        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { openDocLauncher.launch(arrayOf("image/*", "application/pdf")) },
                    modifier = Modifier.testTag("btn_import_file")
                ) {
                    Text("Import Image / PDF")
                }
                OutlinedButton(
                    onClick = { vm.importAsset("a4_test_chart.png") },
                    modifier = Modifier.testTag("btn_load_a4_chart")
                ) {
                    Text("Load A4 Chart")
                }
                OutlinedButton(
                    onClick = { vm.importAsset("test_document_2pages.pdf") },
                    modifier = Modifier.testTag("btn_load_test_pdf")
                ) {
                    Text("Load 2-Page PDF")
                }
            }
        }

        // PDF Page Selector
        if (state.isPdf && state.pdfPageCount > 1) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "PDF Page ${state.pdfCurrentPage + 1} / ${state.pdfPageCount}",
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { vm.selectPdfPage(state.pdfCurrentPage - 1) },
                                enabled = state.pdfCurrentPage > 0,
                                modifier = Modifier.testTag("btn_pdf_prev")
                            ) { Text("Prev") }
                            OutlinedButton(
                                onClick = { vm.selectPdfPage(state.pdfCurrentPage + 1) },
                                enabled = state.pdfCurrentPage + 1 < state.pdfPageCount,
                                modifier = Modifier.testTag("btn_pdf_next")
                            ) { Text("Next Page") }
                        }
                    }
                }
            }
        }

        // Paper Target & Mode
        item {
            Text("Target Physical Size", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PaperTarget.entries.forEach { target ->
                    FilterChip(
                        selected = state.paperTarget == target,
                        onClick = { vm.updateTilingOptions(paperTarget = target) },
                        label = { Text(target.name) },
                        modifier = Modifier.testTag("chip_target_${target.name}")
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            Text("Tiling Mode", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.mode == TilingMode.STRIP_1D,
                    onClick = { vm.updateTilingOptions(mode = TilingMode.STRIP_1D) },
                    label = { Text("Strip Mode (1D)") },
                    modifier = Modifier.testTag("chip_mode_strip")
                )
                FilterChip(
                    selected = state.mode == TilingMode.GRID_2D,
                    onClick = { vm.updateTilingOptions(mode = TilingMode.GRID_2D) },
                    label = { Text("Grid Mode (2D)") },
                    modifier = Modifier.testTag("chip_mode_grid")
                )
            }
        }

        // Overlap & Tile Height Sliders
        item {
            Text("Glue Overlap: ${state.overlapMm.roundToInt()} mm", style = MaterialTheme.typography.labelMedium)
            Slider(
                value = state.overlapMm.toFloat(),
                onValueChange = { vm.updateTilingOptions(overlapMm = it.roundToInt().toDouble()) },
                valueRange = 0f..10f,
                steps = 9
            )
            if (state.mode == TilingMode.GRID_2D) {
                Text("Grid Tile Height: ${state.tileHeightMm.roundToInt()} mm", style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = state.tileHeightMm.toFloat(),
                    onValueChange = { vm.updateTilingOptions(tileHeightMm = (it / 10f).roundToInt() * 10.0) },
                    valueRange = 80f..250f
                )
            }
        }

        // Marks & Orientation Toggles
        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                ToggleItem("Auto-Orient", state.autoOrientation) { vm.updateTilingOptions(autoOrientation = it) }
                ToggleItem("Crop Marks", state.cropMarks) { vm.updateTilingOptions(cropMarks = it) }
                ToggleItem("Crosshairs", state.crosshairs) { vm.updateTilingOptions(crosshairs = it) }
                ToggleItem("Mini-Map", state.miniMapHeader) { vm.updateTilingOptions(miniMapHeader = it) }
            }
            Spacer(Modifier.height(6.dp))
            Text("Rotate & Flip (Orientation)", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 90, 180, 270).forEach { deg ->
                    FilterChip(
                        selected = state.rotationDegrees == deg,
                        onClick = { vm.updateTilingOptions(rotationDegrees = deg) },
                        label = { Text("${deg}°") }
                    )
                }
                FilterChip(
                    selected = state.flipHorizontal,
                    onClick = { vm.updateTilingOptions(flipHorizontal = !state.flipHorizontal) },
                    label = { Text("Flip H") }
                )
                FilterChip(
                    selected = state.flipVertical,
                    onClick = { vm.updateTilingOptions(flipVertical = !state.flipVertical) },
                    label = { Text("Flip V") }
                )
            }
        }

        // Dithering selector
        item {
            Text("1-Bit Dithering Algorithm", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DitherAlgorithm.entries.forEach { alg ->
                    FilterChip(
                        selected = state.ditherAlgorithm == alg,
                        onClick = { vm.updateTilingOptions(ditherAlgorithm = alg) },
                        label = { Text(alg.displayName) },
                        modifier = Modifier.testTag("chip_dither_${alg.name}")
                    )
                }
            }
        }

        // Interactive Strip/Grid Map
        val plan = state.plan
        if (plan != null) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "Tiling Plan: ${plan.rows}×${plan.cols} = ${plan.tiles.size} tiles" +
                                if (plan.rotated) " (Auto-Rotated 90°)" else "",
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Tap any tile cell to preview or selectively reprint:",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(Modifier.height(8.dp))
                        for (r in 0 until plan.rows) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                for (c in 0 until plan.cols) {
                                    val idx = r * plan.cols + c
                                    val tile = plan.tiles[idx]
                                    val selected = idx == state.selectedTileIndex
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(40.dp)
                                            .background(
                                                if (selected) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.surfaceVariant
                                            )
                                            .border(1.dp, MaterialTheme.colorScheme.outline)
                                            .clickable { vm.selectTile(idx) }
                                            .testTag("tile_cell_${tile.label}"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = tile.label,
                                            color = if (selected) MaterialTheme.colorScheme.onPrimary
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                            style = MaterialTheme.typography.labelSmall,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                        }
                    }
                }
            }
        }

        // Live 1-bit Zoomable Preview
        val previewBmp = state.preview1BitBitmap
        if (previewBmp != null) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "1-Bit Live Preview (${previewBmp.width}×${previewBmp.height} dots)",
                        style = MaterialTheme.typography.labelLarge
                    )
                    OutlinedButton(
                        onClick = { zoomScale = if (zoomScale > 1.5f) 1f else 2f },
                        modifier = Modifier.testTag("btn_toggle_zoom")
                    ) {
                        Text(if (zoomScale > 1.5f) "1x Zoom" else "2x Zoom")
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp)
                        .clipToBounds()
                        .background(Color(0xFFEEEEEE))
                        .border(1.dp, Color.Gray)
                        .pointerInput(Unit) {
                            detectTransformGestures { _, _, zoom, _ ->
                                zoomScale = (zoomScale * zoom).coerceIn(1f, 4f)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = previewBmp.asImageBitmap(),
                        contentDescription = "1-bit Tile Preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(scaleX = zoomScale, scaleY = zoomScale)
                    )
                }
            }
        }

        // Print Actions
        if (plan != null) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { vm.startGuidedQueue() },
                        enabled = !state.isPrinting,
                        modifier = Modifier.weight(1f).testTag("btn_guided_print")
                    ) {
                        Text("Guided Queue (${plan.tiles.size})")
                    }
                    OutlinedButton(
                        onClick = { vm.reprintSelectedTile() },
                        enabled = !state.isPrinting,
                        modifier = Modifier.weight(1f).testTag("btn_reprint_selected")
                    ) {
                        val lbl = plan.tiles.getOrNull(state.selectedTileIndex)?.label ?: ""
                        Text("Reprint $lbl")
                    }
                }
            }
        }
    }

    // Guided Print Queue Dialog
    if (state.guidedQueueActive && plan != null) {
        val currentTile = plan.tiles.getOrNull(state.guidedQueueIndex)
        AlertDialog(
            onDismissRequest = { vm.cancelGuidedQueue() },
            title = {
                Text("Guided Print Queue (${state.guidedQueueIndex + 1} / ${plan.tiles.size})")
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Ready to print tile ${currentTile?.label ?: ""}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    state.statusMessage?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall)
                    }
                    Text(
                        text = "Tear off previous strip if needed, then tap Print Tile.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { vm.printCurrentGuidedTile() },
                    enabled = !state.isPrinting,
                    modifier = Modifier.testTag("btn_guided_print_next")
                ) {
                    Text(if (state.isPrinting) "Printing..." else "Print ${currentTile?.label ?: "Tile"}")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { vm.cancelGuidedQueue() },
                    modifier = Modifier.testTag("btn_guided_cancel")
                ) {
                    Text("Close")
                }
            }
        )
    }
}

@Composable
private fun ToggleItem(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(checked = checked, onCheckedChange = onCheckedChange)
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}
