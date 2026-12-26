package com.tileprint.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tileprint.core.imaging.ReceiptBlockType

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReceiptEditorScreen(vm: TilePrintViewModel) {
    val blocks by vm.receiptBlocks.collectAsState()
    val preview by vm.receiptPreview.collectAsState()
    val templates by vm.templates.collectAsState()

    var showSaveDialog by remember { mutableStateOf(false) }
    var showLoadDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .testTag("receipt_list"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text(
                text = "Receipt & Label Builder",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Thermer-style blocks with full Vietnamese Unicode, QR & Code128.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ReceiptBlockType.entries.forEach { t ->
                    OutlinedButton(onClick = { vm.addReceiptBlock(t) }) {
                        Text("+ ${t.name.replace("_", " ")}")
                    }
                }
            }
        }

        itemsIndexed(blocks, key = { idx, b -> "${b.id}_$idx" }) { idx, block ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(block.type.name, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        IconButton(onClick = { vm.removeReceiptBlock(idx) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Remove")
                        }
                    }
                    if (block.type != ReceiptBlockType.DIVIDER) {
                        OutlinedTextField(
                            value = block.primaryText,
                            onValueChange = { vm.updateReceiptBlock(idx, it, block.secondaryText) },
                            label = { Text(if (block.type == ReceiptBlockType.TWO_COLUMN) "Left Item" else "Content") },
                            modifier = Modifier.fillMaxWidth().testTag("receipt_block_primary_$idx")
                        )
                    }
                    if (block.type == ReceiptBlockType.TWO_COLUMN) {
                        Spacer(Modifier.height(4.dp))
                        OutlinedTextField(
                            value = block.secondaryText,
                            onValueChange = { vm.updateReceiptBlock(idx, block.primaryText, it) },
                            label = { Text("Right Value") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        // Template & Print actions
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { showSaveDialog = true },
                    modifier = Modifier.weight(1f).testTag("btn_save_template")
                ) { Text("Save Template") }
                OutlinedButton(
                    onClick = { showLoadDialog = true },
                    modifier = Modifier.weight(1f).testTag("btn_load_template")
                ) { Text("Load (${templates.size})") }
                Button(
                    onClick = { vm.printReceipt() },
                    modifier = Modifier.weight(1f).testTag("btn_print_receipt")
                ) { Text("Print") }
            }
        }

        // Live Thermal Preview
        preview?.let { bmp ->
            item {
                Text("Live Thermal Preview (${bmp.width}×${bmp.height} dots)", style = MaterialTheme.typography.labelLarge)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.White)
                        .border(1.dp, Color.Gray)
                        .padding(8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Receipt Preview",
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

    if (showSaveDialog) {
        var tplName by remember { mutableStateOf("Cafe VN Receipt") }
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("Save Receipt Template") },
            text = {
                OutlinedTextField(
                    value = tplName,
                    onValueChange = { tplName = it },
                    label = { Text("Template Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("input_template_name")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        vm.saveReceiptTemplate(tplName)
                        showSaveDialog = false
                    },
                    modifier = Modifier.testTag("confirm_save_template")
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showSaveDialog = false }) { Text("Cancel") } }
        )
    }

    if (showLoadDialog) {
        AlertDialog(
            onDismissRequest = { showLoadDialog = false },
            title = { Text("Load Template") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (templates.isEmpty()) {
                        Text("No saved templates yet.")
                    } else {
                        templates.forEach { tpl ->
                            OutlinedButton(
                                onClick = {
                                    vm.loadReceiptTemplate(tpl)
                                    showLoadDialog = false
                                },
                                modifier = Modifier.fillMaxWidth().testTag("load_template_${tpl.id}")
                            ) {
                                Text(tpl.name)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showLoadDialog = false }) { Text("Close") } }
        )
    }
}
