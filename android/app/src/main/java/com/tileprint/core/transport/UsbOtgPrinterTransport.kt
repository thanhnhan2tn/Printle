package com.tileprint.core.transport

import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import com.tileprint.core.escpos.EscPosEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * First-party Android USB OTG Host bulk-out ESC/POS transport.
 */
class UsbOtgPrinterTransport(
    private val context: Context,
    private val deviceId: Int
) : PrinterTransport {

    private var connection: UsbDeviceConnection? = null
    private var usbInterface: UsbInterface? = null
    private var outEndpoint: UsbEndpoint? = null

    override val isConnected: Boolean
        get() = connection != null && outEndpoint != null

    override suspend fun connect() = withContext(Dispatchers.IO) {
        val usbMgr = context.getSystemService(Context.USB_SERVICE) as UsbManager
        val device = usbMgr.deviceList.values.firstOrNull { it.deviceId == deviceId }
            ?: throw IllegalStateException("USB printer deviceId=$deviceId not found")
        if (!usbMgr.hasPermission(device)) {
            throw SecurityException("USB permission not granted for ${device.deviceName}")
        }

        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            for (e in 0 until intf.endpointCount) {
                val ep = intf.getEndpoint(e)
                if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK && ep.direction == UsbConstants.USB_DIR_OUT) {
                    val conn = usbMgr.openDevice(device)
                        ?: throw IllegalStateException("Failed to open USB device")
                    if (!conn.claimInterface(intf, true)) {
                        conn.close()
                        throw IllegalStateException("Failed to claim USB interface")
                    }
                    connection = conn
                    usbInterface = intf
                    outEndpoint = ep
                    return@withContext
                }
            }
        }
        throw IllegalStateException("No USB bulk OUT endpoint found")
    }

    override suspend fun send(data: ByteArray, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val conn = connection ?: throw IllegalStateException("USB not connected")
        val ep = outEndpoint ?: throw IllegalStateException("No USB OUT endpoint")
        val chunks = EscPosEncoder.chunk(data, ep.maxPacketSize.coerceAtLeast(64))
        var sent = 0
        for (chunk in chunks) {
            val written = conn.bulkTransfer(ep, chunk, chunk.size, 5000)
            if (written < 0) throw IllegalStateException("USB bulkTransfer failed ($written)")
            sent += chunk.size
            onProgress(sent.toFloat() / data.size.coerceAtLeast(1))
        }
    }

    override suspend fun disconnect(): Unit = withContext(Dispatchers.IO) {
        try {
            usbInterface?.let { connection?.releaseInterface(it) }
            connection?.close()
        } catch (_: Exception) {
        } finally {
            connection = null
            usbInterface = null
            outEndpoint = null
        }
    }
}
