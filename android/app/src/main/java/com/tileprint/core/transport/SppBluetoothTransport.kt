package com.tileprint.core.transport

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import com.tileprint.core.escpos.EscPosEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.util.UUID

/**
 * First-party Android Bluetooth Classic RFCOMM SPP transport.
 */
@SuppressLint("MissingPermission")
class SppBluetoothTransport(
    private val context: Context,
    private val macAddress: String
) : PrinterTransport {

    private var socket: BluetoothSocket? = null
    private var out: OutputStream? = null

    override val isConnected: Boolean
        get() = socket?.isConnected == true

    override suspend fun connect() = withContext(Dispatchers.IO) {
        val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = mgr.adapter ?: throw IllegalStateException("Bluetooth not supported")
        val device = adapter.getRemoteDevice(macAddress)
        adapter.cancelDiscovery()
        val s = device.createRfcommSocketToServiceRecord(SPP_UUID)
        s.connect()
        socket = s
        out = s.outputStream
    }

    override suspend fun send(data: ByteArray, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val stream = out ?: throw IllegalStateException("SPP transport not connected")
        val chunks = EscPosEncoder.chunk(data, 1024)
        var sent = 0
        for (chunk in chunks) {
            stream.write(chunk)
            stream.flush()
            sent += chunk.size
            onProgress(sent.toFloat() / data.size.coerceAtLeast(1))
            delay(8)
        }
    }

    override suspend fun disconnect(): Unit = withContext(Dispatchers.IO) {
        try {
            out?.close()
            socket?.close()
        } catch (_: Exception) {
        } finally {
            out = null
            socket = null
        }
    }

    companion object {
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }
}
