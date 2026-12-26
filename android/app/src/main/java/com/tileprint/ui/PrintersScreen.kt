package com.tileprint.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BluetoothSearching
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import com.tileprint.core.transport.BluetoothPrinterScanner
import com.tileprint.core.transport.TransportType

@Composable
fun PrintersScreen(vm: TilePrintViewModel) {
    val printers by vm.printers.collectAsState()
    val connectedId by vm.connectedPrinterId.collectAsState()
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Printer Manager",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Auto-discover Bluetooth (MTP-2, SPP/BLE), USB OTG, TCP 9100.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(onClick = { vm.openConnectPopup(null) }) {
                        Icon(Icons.Default.BluetoothSearching, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(" Scan", modifier = Modifier.padding(start = 4.dp))
                    }
                }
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
                                val connLabel = if (connectedId == printer.id) " • Connected" else ""
                                Text(
                                    text = "${printer.paperWidthMm}mm (${printer.printableDots} dots)$connLabel",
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
            vm = vm,
            onDismiss = {
                vm.scanner.stopScan()
                showAddDialog = false
            },
            onConfirm = { name, type, address, widthMm ->
                vm.scanner.stopScan()
                vm.addPrinter(name, type, address, widthMm)
                showAddDialog = false
            }
        )
    }
}

@Composable
private fun AddPrinterDialog(
    vm: TilePrintViewModel,
    onDismiss: () -> Unit,
    onConfirm: (String, TransportType, String, Int) -> Unit
) {
    var name by remember { mutableStateOf("TCP Lab Printer") }
    var selectedType by remember { mutableStateOf(TransportType.TCP_RAW) }
    var address by remember { mutableStateOf("127.0.0.1:9100") }
    var widthMm by remember { mutableIntStateOf(58) }

    val discovered by vm.scanner.devices.collectAsState()
    val isScanning by vm.scanner.isScanning.collectAsState()
    val scanStatus by vm.scanner.scanStatus.collectAsState()

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted.values.all { it }) {
            vm.scanner.startScan()
        }
    }

    LaunchedEffect(Unit) {
        if (vm.scanner.hasScanPermissions()) {
            vm.scanner.startScan()
        } else {
            permLauncher.launch(BluetoothPrinterScanner.requiredPermissions())
        }
    }

    DisposableEffect(Unit) {
        onDispose { vm.scanner.stopScan() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Add / Discover Printer")
                IconButton(onClick = {
                    if (vm.scanner.hasScanPermissions()) vm.scanner.startScan()
                    else permLauncher.launch(BluetoothPrinterScanner.requiredPermissions())
                }) {
                    if (isScanning) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = "Rescan")
                    }
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = scanStatus ?: "Tap a discovered Bluetooth/USB printer below:",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                if (discovered.isNotEmpty()) {
                    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 150.dp)) {
                        items(discovered, key = { it.address }) { dev ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp)
                                    .clickable {
                                        vm.connectAndActivateDiscovered(dev, widthMm)
                                        onDismiss()
                                    },
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer
                                )
                            ) {
                                Column(modifier = Modifier.padding(8.dp)) {
                                    Text(dev.name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        text = "${dev.transportType.name} • ${dev.address}" +
                                            if (dev.isPaired) " • Paired" else "",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                    }
                    HorizontalDivider()
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Printer Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("input_printer_name")
                )
                Text("Transport", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        TransportType.BLUETOOTH_SPP,
                        TransportType.BLUETOOTH_BLE,
                        TransportType.TCP_RAW,
                        TransportType.VIRTUAL_MOCK
                    ).forEach { t ->
                        FilterChip(
                            selected = selectedType == t,
                            onClick = { selectedType = t },
                            label = {
                                Text(
                                    when (t) {
                                        TransportType.BLUETOOTH_SPP -> "SPP"
                                        TransportType.BLUETOOTH_BLE -> "BLE"
                                        TransportType.TCP_RAW -> "TCP"
                                        else -> "Mock"
                                    }
                                )
                            }
                        )
                    }
                }
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("Address (MAC or host:port)") },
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

/**
 * Thermer-style popup shown when tapping Print without an active connected Bluetooth/USB printer.
 * Auto-scans Bluetooth Classic (SPP / MTP-2), BLE, USB OTG, and saved printers;
 * tapping any printer connects and immediately executes the pending print job.
 */
@Composable
fun ConnectPrinterPopup(
    vm: TilePrintViewModel,
    onDismiss: () -> Unit
) {
    val discovered by vm.scanner.devices.collectAsState()
    val saved by vm.printers.collectAsState()
    val isScanning by vm.scanner.isScanning.collectAsState()
    val scanStatus by vm.scanner.scanStatus.collectAsState()
    var widthMm by remember { mutableIntStateOf(58) }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted.values.all { it }) {
            vm.scanner.startScan()
        }
    }

    LaunchedEffect(Unit) {
        if (vm.scanner.hasScanPermissions()) {
            vm.scanner.startScan()
        } else {
            permLauncher.launch(BluetoothPrinterScanner.requiredPermissions())
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Select Online Printer", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                IconButton(onClick = {
                    if (vm.scanner.hasScanPermissions()) vm.scanner.startScan()
                    else permLauncher.launch(BluetoothPrinterScanner.requiredPermissions())
                }) {
                    if (isScanning) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = "Rescan")
                    }
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = scanStatus ?: "Scanning for Bluetooth (MTP-2, SPP, BLE) & USB printers...",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(58, 80).forEach { w ->
                        FilterChip(
                            selected = widthMm == w,
                            onClick = { widthMm = w },
                            label = { Text("${w}mm") }
                        )
                    }
                }

                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp)) {
                    if (discovered.isNotEmpty()) {
                        item {
                            Text("Discovered Nearby", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        }
                        items(discovered, key = { "disc_${it.address}" }) { dev ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp)
                                    .clickable { vm.connectAndActivateDiscovered(dev, widthMm) },
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(dev.name, fontWeight = FontWeight.Bold)
                                    Text(
                                        text = "${dev.transportType.label} • ${dev.address}" +
                                            if (dev.isPaired) " • Paired" else "",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }
                    }

                    if (saved.isNotEmpty()) {
                        item {
                            Spacer(Modifier.height(6.dp))
                            Text("Saved Printers", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        }
                        items(saved, key = { "saved_${it.id}" }) { p ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp)
                                    .clickable { vm.connectSavedPrinter(p) }
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(p.name, fontWeight = FontWeight.SemiBold)
                                    Text("${p.transportType} • ${p.address}", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
