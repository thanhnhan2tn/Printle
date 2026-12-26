package com.tileprint.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "printer_profiles")
data class PrinterProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val transportType: String, // VIRTUAL_MOCK, TCP_RAW, BLUETOOTH_SPP, BLUETOOTH_BLE, USB_OTG
    val address: String,       // e.g. "127.0.0.1:9100" or MAC or "virtual"
    val paperWidthMm: Int = 58,
    val printableDots: Int = 384,
    val isActive: Boolean = false
)

@Entity(tableName = "receipt_templates")
data class ReceiptTemplateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val blocksJson: String,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "print_history")
data class PrintHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val printerName: String,
    val widthDots: Int,
    val heightDots: Int,
    val bytesSent: Int,
    val success: Boolean,
    val createdAtMs: Long = System.currentTimeMillis()
)
