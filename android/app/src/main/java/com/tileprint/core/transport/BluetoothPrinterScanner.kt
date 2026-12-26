package com.tileprint.core.transport

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class DiscoveredPrinter(
    val name: String,
    val address: String,
    val transportType: TransportType,
    val isPaired: Boolean = false,
    val rssi: Int? = null
)

/**
 * First-party Android scanner for Paired Bluetooth, Live Classic SPP Discovery (MTP-2, etc.),
 * Live BLE GATT Scan, and USB OTG printers.
 */
class BluetoothPrinterScanner(private val context: Context) {

    private val _devices = MutableStateFlow<List<DiscoveredPrinter>>(emptyList())
    val devices: StateFlow<List<DiscoveredPrinter>> = _devices.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _scanStatus = MutableStateFlow<String?>(null)
    val scanStatus: StateFlow<String?> = _scanStatus.asStateFlow()

    private val deviceMap = LinkedHashMap<String, DiscoveredPrinter>()
    private var receiverRegistered = false
    private var bleScanner: BluetoothLeScanner? = null

    private val classicReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                BluetoothDevice.ACTION_FOUND -> {
                    val dev: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    }
                    val rssi = intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE).toInt()
                    dev?.let { addBluetoothDevice(it, rssi = if (rssi != Short.MIN_VALUE.toInt()) rssi else null) }
                }
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                    _isScanning.value = false
                    _scanStatus.value = "Found ${deviceMap.size} device(s)"
                }
            }
        }
    }

    private val bleCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            addBluetoothDevice(result.device, rssi = result.rssi, forceBleIfUnknown = true)
        }
    }

    fun hasScanPermissions(): Boolean {
        return requiredPermissions().all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    @SuppressLint("MissingPermission")
    fun startScan() {
        if (!hasScanPermissions()) {
            _scanStatus.value = "Bluetooth permission required"
            return
        }
        val btMgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = btMgr?.adapter
        if (adapter == null) {
            _scanStatus.value = "Bluetooth not supported on this device"
            return
        }
        if (!adapter.isEnabled) {
            _scanStatus.value = "Please turn ON Bluetooth to discover printers"
            return
        }

        stopScan()
        deviceMap.clear()

        // 1. Load Paired/Bonded Bluetooth devices immediately (MTP-2 if already paired)
        try {
            adapter.bondedDevices?.forEach { dev ->
                addBluetoothDevice(dev, isPairedOverride = true)
            }
        } catch (_: SecurityException) {
        }

        // 2. Load connected USB OTG printers
        try {
            val usbMgr = context.getSystemService(Context.USB_SERVICE) as? UsbManager
            usbMgr?.deviceList?.values?.forEach { usb ->
                val key = "USB:${usb.deviceId}"
                deviceMap[key] = DiscoveredPrinter(
                    name = usb.productName ?: "USB Printer (${usb.vendorId}:${usb.productId})",
                    address = usb.deviceId.toString(),
                    transportType = TransportType.USB_OTG,
                    isPaired = true
                )
            }
        } catch (_: Exception) {
        }

        publishSorted()
        _isScanning.value = true
        _scanStatus.value = "Scanning Bluetooth Classic (SPP) & BLE..."

        // 3. Register Classic Bluetooth discovery receiver
        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(BluetoothDevice.ACTION_FOUND)
                addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(classicReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                context.registerReceiver(classicReceiver, filter)
            }
            receiverRegistered = true
        }

        try {
            if (adapter.isDiscovering) adapter.cancelDiscovery()
            adapter.startDiscovery()
        } catch (_: SecurityException) {
        }

        // 4. Start BLE scan concurrently
        try {
            bleScanner = adapter.bluetoothLeScanner
            val settings = ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build()
            bleScanner?.startScan(null, settings, bleCallback)
        } catch (_: Exception) {
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        _isScanning.value = false
        try {
            val btMgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            if (hasScanPermissions()) {
                btMgr?.adapter?.cancelDiscovery()
                bleScanner?.stopScan(bleCallback)
            }
        } catch (_: Exception) {
        }
        if (receiverRegistered) {
            try {
                context.unregisterReceiver(classicReceiver)
            } catch (_: Exception) {
            }
            receiverRegistered = false
        }
    }

    @SuppressLint("MissingPermission")
    private fun addBluetoothDevice(
        device: BluetoothDevice,
        rssi: Int? = null,
        isPairedOverride: Boolean? = null,
        forceBleIfUnknown: Boolean = false
    ) {
        val addr = device.address ?: return
        val rawName = try {
            device.name
        } catch (_: SecurityException) {
            null
        }
        val paired = isPairedOverride ?: try {
            device.bondState == BluetoothDevice.BOND_BONDED
        } catch (_: SecurityException) {
            false
        }

        val devType = try {
            device.type
        } catch (_: SecurityException) {
            BluetoothDevice.DEVICE_TYPE_UNKNOWN
        }

        // MTP-2 & most thermal printers are Classic or Dual -> prefer SPP unless strictly LE
        val transport = when {
            devType == BluetoothDevice.DEVICE_TYPE_LE -> TransportType.BLUETOOTH_BLE
            devType == BluetoothDevice.DEVICE_TYPE_CLASSIC -> TransportType.BLUETOOTH_SPP
            devType == BluetoothDevice.DEVICE_TYPE_DUAL -> TransportType.BLUETOOTH_SPP
            forceBleIfUnknown -> TransportType.BLUETOOTH_BLE
            else -> TransportType.BLUETOOTH_SPP
        }

        val existing = deviceMap[addr]
        val finalName = rawName?.takeIf { it.isNotBlank() } ?: existing?.name ?: "BT Device ($addr)"
        // If already known as SPP (paired/classic), don't downgrade to BLE
        val finalTransport = if (existing?.transportType == TransportType.BLUETOOTH_SPP) {
            TransportType.BLUETOOTH_SPP
        } else {
            transport
        }

        deviceMap[addr] = DiscoveredPrinter(
            name = finalName,
            address = addr,
            transportType = finalTransport,
            isPaired = paired || (existing?.isPaired == true),
            rssi = rssi ?: existing?.rssi
        )
        publishSorted()
    }

    private fun publishSorted() {
        _devices.value = deviceMap.values.sortedWith(
            compareByDescending<DiscoveredPrinter> { isLikelyPrinter(it.name) }
                .thenByDescending { it.isPaired }
                .thenByDescending { it.rssi ?: Int.MIN_VALUE }
        )
    }

    private fun isLikelyPrinter(name: String): Boolean {
        val u = name.uppercase()
        return u.contains("MTP") || u.contains("PT-") || u.contains("XP-") ||
            u.contains("PRINTER") || u.contains("POS") || u.contains("RPP") ||
            u.contains("THERM") || u.contains("BLUE") || u.contains("58") || u.contains("80")
    }

    companion object {
        fun requiredPermissions(): Array<String> {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                arrayOf(
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_CONNECT
                )
            } else {
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
            }
        }
    }
}
