package com.tileprint.core.transport

enum class TransportType(val label: String) {
    VIRTUAL_MOCK("Virtual Mock Roll"),
    TCP_RAW("TCP/IP (Port 9100)"),
    BLUETOOTH_SPP("Bluetooth Classic (SPP)"),
    BLUETOOTH_BLE("Bluetooth Low Energy (BLE)"),
    USB_OTG("USB OTG")
}

interface PrinterTransport {
    val isConnected: Boolean
    suspend fun connect()
    suspend fun send(data: ByteArray, onProgress: (Float) -> Unit = {})
    suspend fun disconnect()
}
