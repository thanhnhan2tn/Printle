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
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun HomeScreen(
    vm: TilePrintViewModel,
    onNavigate: (String) -> Unit
) {
    val printers by vm.printers.collectAsState()
    val history by vm.history.collectAsState()
    val active = printers.firstOrNull { it.isActive } ?: printers.firstOrNull()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = "Printile",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Thermal & Tile Print • 100% Offline ESC/POS",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Active Printer", style = MaterialTheme.typography.labelMedium)
                        Text(
                            text = active?.name ?: "No printer selected",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (active != null) {
                            Text(
                                text = "${active.transportType} • ${active.paperWidthMm}mm (${active.printableDots} dots)",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    Icon(Icons.Default.Print, contentDescription = null)
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                QuickActionCard(
                    title = "Tiling Studio",
                    subtitle = "1:1 A4/A3 Poster",
                    icon = Icons.Default.GridOn,
                    modifier = Modifier.weight(1f).testTag("home_tiling"),
                    onClick = { onNavigate("tiling") }
                )
                QuickActionCard(
                    title = "Receipt Builder",
                    subtitle = "Unicode + QR/Bar",
                    icon = Icons.Default.ReceiptLong,
                    modifier = Modifier.weight(1f).testTag("home_receipt"),
                    onClick = { onNavigate("receipt") }
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                QuickActionCard(
                    title = "Printers",
                    subtitle = "TCP / BLE / SPP / USB",
                    icon = Icons.Default.Print,
                    modifier = Modifier.weight(1f).testTag("home_printers"),
                    onClick = { onNavigate("printers") }
                )
                QuickActionCard(
                    title = "Mock Roll",
                    subtitle = "Virtual Paper Viewer",
                    icon = Icons.Default.Visibility,
                    modifier = Modifier.weight(1f).testTag("home_roll"),
                    onClick = { onNavigate("roll") }
                )
            }
        }

        item {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Recent Print Jobs",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }

        if (history.isEmpty()) {
            item {
                Text(
                    text = "No print jobs yet. Try Test Print in Printers or open Tiling Studio.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(history) { job ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(job.title, fontWeight = FontWeight.Medium)
                        Text(
                            text = "${job.printerName} • ${job.widthDots}x${job.heightDots} dots • ${job.bytesSent} B",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickActionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    ElevatedCard(onClick = onClick, modifier = modifier) {
        Column(modifier = Modifier.padding(14.dp)) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(8.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
