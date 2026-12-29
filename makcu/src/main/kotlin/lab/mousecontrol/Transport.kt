package lab.mousecontrol

import com.fazecast.jSerialComm.SerialPort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

object MakcuProtocol {
    fun versionRequest() = "km.version()\r\n"
    fun moveRequest(delta: MotionDelta) = "km.move(${delta.x},${delta.y})\r\n"
    fun responseComplete(buffer: String) = buffer.endsWith(">>> ")
}

class SimulatorTransport : MotionTransport {
    private var connected = false
    var position = MotionPoint()
        private set

    override suspend fun connect(): String {
        connected = true
        position = MotionPoint()
        return "MAKCU simulator (software only)"
    }

    override suspend fun move(delta: MotionDelta) {
        check(connected) { "Simulator disconnected" }
        position = position.movedBy(delta)
    }

    override suspend fun disconnect() { connected = false }
}

/**
 * Physical transport for the next milestone; not selected automatically.
 * It implements only version probing and explicit, bounded, single movement.
 * Tested firmware and response framing must be confirmed on the real device.
 */
class SerialMakcuTransport(
    private val portName: String,
    private val baudRate: Int,
) : MotionTransport {
    private val lock = Mutex()
    private var port: SerialPort? = null

    override suspend fun connect(): String = lock.withLock {
        withContext(Dispatchers.IO) {
            check(port == null) { "Already connected" }
            require(baudRate == 115200 || baudRate == 4000000)
            val candidate = SerialPort.getCommPort(portName)
            candidate.setComPortParameters(baudRate, 8, SerialPort.ONE_STOP_BIT, SerialPort.NO_PARITY)
            candidate.setComPortTimeouts(SerialPort.TIMEOUT_NONBLOCKING, 0, 0)
            check(candidate.openPort()) { "Cannot open $portName" }
            port = candidate
            try {
                val response = exchange(MakcuProtocol.versionRequest())
                check(response.contains("MAKCU", ignoreCase = true)) { "Unrecognized MAKCU response: $response" }
                response.replace(">>> ", "").trim().take(200)
            } catch (e: Exception) {
                candidate.closePort()
                port = null
                throw e
            }
        }
    }

    override suspend fun move(delta: MotionDelta) = lock.withLock {
        withContext(Dispatchers.IO) {
            exchange(MakcuProtocol.moveRequest(delta))
            Unit
        }
    }

    override suspend fun disconnect() = lock.withLock {
        withContext(Dispatchers.IO) {
            port?.closePort()
            port = null
        }
    }

    private fun exchange(command: String): String {
        val active = checkNotNull(port) { "Disconnected" }
        val payload = command.toByteArray(Charsets.US_ASCII)
        check(active.writeBytes(payload, payload.size) == payload.size) { "Short serial write" }
        val result = ByteArrayOutputStream()
        val buffer = ByteArray(256)
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(750)
        while (System.nanoTime() < deadline) {
            val count = active.readBytes(buffer, buffer.size)
            check(count >= 0) { "Serial read failed" }
            if (count > 0) {
                result.write(buffer, 0, count)
                check(result.size() <= 8192) { "Unexpected serial response size" }
                val text = result.toString(Charsets.US_ASCII)
                if (MakcuProtocol.responseComplete(text)) return text
            } else Thread.sleep(5)
        }
        error("No MAKCU prompt before timeout")
    }

    companion object {
        fun availablePorts(): List<String> = SerialPort.getCommPorts().map { it.systemPortName }
    }
}
