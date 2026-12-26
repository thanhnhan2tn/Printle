package com.tileprint.core.transport

import android.annotation.SuppressLint
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import com.tileprint.core.escpos.EscPosEncoder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * First-party Android BLE GATT transport with dynamic writable characteristic discovery,
 * MTU negotiation, and chunked write flow control.
 */
@SuppressLint("MissingPermission")
class BlePrinterTransport(
    private val context: Context,
    private val macAddress: String
) : PrinterTransport {

    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private var negotiatedMtu = 20
    private var connected = false
    private var connectDeferred: CompletableDeferred<Unit>? = null
    private var writeDeferred: CompletableDeferred<Unit>? = null

    override val isConnected: Boolean get() = connected && writeChar != null

    override suspend fun connect() = withContext(Dispatchers.Main) {
        val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = mgr.adapter ?: throw IllegalStateException("Bluetooth not supported")
        val device = adapter.getRemoteDevice(macAddress)
        val deferred = CompletableDeferred<Unit>()
        connectDeferred = deferred

        gatt = device.connectGatt(context, false, object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    connected = true
                    g.requestMtu(247)
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    connected = false
                    if (!deferred.isCompleted) {
                        deferred.completeExceptionally(IllegalStateException("BLE disconnected (status=$status)"))
                    }
                }
            }

            override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
                negotiatedMtu = (mtu - 3).coerceIn(20, 244)
                g.discoverServices()
            }

            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                // Dynamic discovery: find first writable characteristic (WRITE or WRITE_NO_RESPONSE)
                val found = g.services.asSequence()
                    .flatMap { it.characteristics.asSequence() }
                    .firstOrNull { ch ->
                        val props = ch.properties
                        (props and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0 ||
                            (props and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0
                    }
                if (found != null) {
                    writeChar = found
                    deferred.complete(Unit)
                } else {
                    deferred.completeExceptionally(IllegalStateException("No writable BLE GATT characteristic found"))
                }
            }

            override fun onCharacteristicWrite(
                g: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int
            ) {
                writeDeferred?.complete(Unit)
            }
        })

        withTimeout(10_000L) {
            deferred.await()
        }
    }

    override suspend fun send(data: ByteArray, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val g = gatt ?: throw IllegalStateException("BLE not connected")
        val ch = writeChar ?: throw IllegalStateException("No BLE writable characteristic")
        val useNoResp = (ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
        val writeType = if (useNoResp) {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        }

        val chunks = EscPosEncoder.chunk(data, negotiatedMtu)
        var sent = 0
        for (chunk in chunks) {
            val wd = CompletableDeferred<Unit>()
            writeDeferred = wd
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeCharacteristic(ch, chunk, writeType)
            } else {
                @Suppress("DEPRECATION")
                ch.writeType = writeType
                @Suppress("DEPRECATION")
                ch.value = chunk
                @Suppress("DEPRECATION")
                g.writeCharacteristic(ch)
            }
            if (!useNoResp) {
                withTimeout(3000L) { wd.await() }
            } else {
                delay(10)
            }
            sent += chunk.size
            onProgress(sent.toFloat() / data.size.coerceAtLeast(1))
        }
    }

    override suspend fun disconnect(): Unit = withContext(Dispatchers.Main) {
        try {
            gatt?.disconnect()
            gatt?.close()
        } catch (_: Exception) {
        } finally {
            gatt = null
            writeChar = null
            connected = false
        }
    }
}
