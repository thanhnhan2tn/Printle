package com.tileprint.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tileprint.core.transport.TransportType

@Composable
fun PrintersScreen(vm: TilePrintViewModel) {
    val printers by vm.printers.collectAsState()
    var showAddDialog by remember { mutableStateOf(false) }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                modifier = Modifier.testTag("add_printer_fab")
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Printer")
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    text = "Printer Manager",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Configure TCP 9100, Bluetooth SPP/BLE, USB OTG, or Virtual Mock Roll.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            items(printers, key = { it.id }) { printer ->
                val containerColor = if (printer.isActive) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                }
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("printer_card_${printer.id}"),
                    colors = CardDefaults.cardColors(containerColor = containerColor)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(printer.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    if (printer.isActive) {
                                        Icon(
                                            Icons.Default.CheckCircle,
                                            contentDescription = "Active",
                                            modifier = Modifier.padding(start = 6.dp),
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                Text(
                                    text = "${printer.transportType} • ${printer.address}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    text = "${printer.paperWidthMm}mm (${printer.printableDots} dots)",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            IconButton(onClick = { vm.deletePrinter(printer) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete")
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!printer.isActive) {
                                OutlinedButton(
                                    onClick = { vm.selectPrinter(printer.id) },
                                    modifier = Modifier.testTag("select_printer_${printer.id}")
                                ) {
                                    Text("Set Active")
                                }
                            }
                            Button(
                                onClick = {
                                    vm.selectPrinter(printer.id)
                                    vm.printTestSlip(printer)
                                },
                                modifier = Modifier.testTag("test_print_${printer.id}")
                            ) {
                                Text("Test Print")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddPrinterDialog(
            onDismiss = { showAddDialog = false },
            onConfirm = { name, type, address, widthMm ->
                vm.addPrinter(name, type, address, widthMm)
                showAddDialog = false
            }
        )
    }
}

@Composable
private fun AddPrinterDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, TransportType, String, Int) -> Unit
) {
    var name by remember { mutableStateOf("TCP Lab Printer") }
    var selectedType by remember { mutableStateOf(TransportType.TCP_RAW) }
    var address by remember { mutableStateOf("127.0.0.1:9100") }
    var widthMm by remember { mutableIntStateOf(58) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Printer") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Printer Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("input_printer_name")
                )
                Text("Transport", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(TransportType.TCP_RAW, TransportType.VIRTUAL_MOCK, TransportType.BLUETOOTH_BLE).forEach { t ->
                        FilterChip(
                            selected = selectedType == t,
                            onClick = { selectedType = t },
                            label = { Text(t.name.substringBefore("_")) }
                        )
                    }
                }
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("Address (host:port or MAC)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("input_printer_address")
                )
                Text("Paper Width", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(58, 80).forEach { w ->
                        FilterChip(
                            selected = widthMm == w,
                            onClick = { widthMm = w },
                            label = { Text("${w}mm (${if (w == 80) 576 else 384} dots)") }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name, selectedType, address, widthMm) },
                modifier = Modifier.testTag("confirm_add_printer")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
