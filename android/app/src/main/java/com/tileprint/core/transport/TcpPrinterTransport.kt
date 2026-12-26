package com.tileprint.core.transport

import com.tileprint.core.escpos.EscPosEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Pure first-party TCP/IP RAW Port 9100 ESC/POS transport.
 */
class TcpPrinterTransport(
    private val host: String,
    private val port: Int = 9100,
    private val chunkSize: Int = 4096
) : PrinterTransport {

    private var socket: Socket? = null
    private var out: BufferedOutputStream? = null

    override val isConnected: Boolean
        get() = socket?.isConnected == true && socket?.isClosed == false

    override suspend fun connect() = withContext(Dispatchers.IO) {
        val s = Socket()
        s.connect(InetSocketAddress(host, port), 5000)
        s.soTimeout = 5000
        socket = s
        out = BufferedOutputStream(s.getOutputStream())
    }

    override suspend fun send(data: ByteArray, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val stream = out ?: throw IllegalStateException("TCP transport not connected")
        val chunks = EscPosEncoder.chunk(data, chunkSize)
        var sent = 0
        for (chunk in chunks) {
            stream.write(chunk)
            sent += chunk.size
            onProgress(sent.toFloat() / data.size.coerceAtLeast(1))
        }
        stream.flush()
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
}
