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
 * Uses a 3-tier socket connection fallback (Secure -> Insecure -> Reflection channel 1)
 * for broad compatibility with MTP-2, Goojprt, Xprinter, and standard ESC/POS printers.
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
        if (!adapter.isEnabled) throw IllegalStateException("Bluetooth is turned OFF")

        val device = adapter.getRemoteDevice(macAddress)
        try {
            adapter.cancelDiscovery()
        } catch (_: SecurityException) {
        }

        val attempts: List<() -> BluetoothSocket> = listOf(
            { device.createRfcommSocketToServiceRecord(SPP_UUID) },
            { device.createInsecureRfcommSocketToServiceRecord(SPP_UUID) },
            {
                val m = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                m.invoke(device, 1) as BluetoothSocket
            }
        )

        var lastError: Exception? = null
        for (factory in attempts) {
            var candidate: BluetoothSocket? = null
            try {
                candidate = factory()
                candidate.connect()
                socket = candidate
                out = candidate.outputStream
                return@withContext
            } catch (e: Exception) {
                lastError = e
                try {
                    candidate?.close()
                } catch (_: Exception) {
                }
            }
        }
        throw IllegalStateException("SPP connect failed for $macAddress: ${lastError?.message}", lastError)
    }

    override suspend fun send(data: ByteArray, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val stream = out ?: throw IllegalStateException("SPP transport not connected")
        val chunks = EscPosEncoder.chunk(data, 512)
        var sent = 0
        for (chunk in chunks) {
            stream.write(chunk)
            stream.flush()
            sent += chunk.size
            onProgress(sent.toFloat() / data.size.coerceAtLeast(1))
            delay(12)
        }
    }

    override suspend fun disconnect(): Unit = withContext(Dispatchers.IO) {
        try {
            out?.flush()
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
