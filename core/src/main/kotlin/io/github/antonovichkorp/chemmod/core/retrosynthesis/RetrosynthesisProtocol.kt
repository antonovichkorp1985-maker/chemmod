package io.github.antonovichkorp.chemmod.core.retrosynthesis

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Protobuf-wire-compatible binary framing and loopback TCP sidecar transport (plan 5.1 & 5.2).
 *
 * Uses length-prefixed Proto3 wire frames (varint tags + length-delimited strings/messages)
 * matching `sidecar/proto/retrosynthesis.proto` 1:1 without external protobuf runtime dependencies.
 * Fault isolation: if the sidecar process is dead, killed mid-request, or times out,
 * [RetrosynthesisSidecarClient] catches all I/O faults cleanly and delegates to [RetrosynthesisSolver.planLastStepFallback]
 * so world physics is never disrupted.
 */
object RetrosynthesisProtocol {
    private const val MAX_FRAME_BYTES = 2 * 1024 * 1024

    fun encodeRequest(req: RetrosynthesisRequest): ByteArray {
        val out = ByteArrayOutputStream()
        writeString(out, 1, req.targetSmiles)
        writeString(out, 2, req.targetCanonicalKey)
        for (avail in req.availableSmiles) writeString(out, 3, avail)
        writeVarintField(out, 4, req.maxDepth.toLong())
        writeVarintField(out, 5, req.maxRoutes.toLong())
        writeVarintField(out, 6, if (req.antiSpoiler) 1L else 0L)
        writeVarintField(out, 7, req.timeoutMillis.toLong())
        return out.toByteArray()
    }

    fun decodeRequest(bytes: ByteArray): RetrosynthesisRequest {
        var targetSmiles = ""
        var targetKey = ""
        val available = mutableListOf<String>()
        var maxDepth = 4
        var maxRoutes = 3
        var antiSpoiler = true
        var timeoutMs = 1500
        val reader = WireReader(bytes)
        while (reader.hasMore()) {
            val tag = reader.readVarint().toInt()
            val field = tag ushr 3
            val wireType = tag and 0x7
            when (field) {
                1 -> targetSmiles = reader.readString()
                2 -> targetKey = reader.readString()
                3 -> available += reader.readString()
                4 -> maxDepth = reader.readVarint().toInt()
                5 -> maxRoutes = reader.readVarint().toInt()
                6 -> antiSpoiler = reader.readVarint() != 0L
                7 -> timeoutMs = reader.readVarint().toInt()
                else -> reader.skip(wireType)
            }
        }
        return RetrosynthesisRequest(targetSmiles, targetKey, available, maxDepth, maxRoutes, antiSpoiler, timeoutMs)
    }

    fun encodeResponse(res: RetrosynthesisResult): ByteArray {
        val out = ByteArrayOutputStream()
        for (route in res.routes) {
            writeBytes(out, 1, encodeRoute(route))
        }
        writeVarintField(out, 2, if (res.source == RouteSource.CACHE) 1L else 0L)
        writeVarintField(out, 3, if (res.simplified) 1L else 0L)
        writeVarintField(out, 4, res.elapsedMicros)
        res.errorMessage?.let { writeString(out, 5, it) }
        return out.toByteArray()
    }

    fun decodeResponse(bytes: ByteArray): RetrosynthesisResult {
        val routes = mutableListOf<SynthesisRoute>()
        var fromCache = false
        var simplified = false
        var elapsedMicros = 0L
        var errorMessage: String? = null
        val reader = WireReader(bytes)
        while (reader.hasMore()) {
            val tag = reader.readVarint().toInt()
            val field = tag ushr 3
            val wireType = tag and 0x7
            when (field) {
                1 -> routes += decodeRoute(reader.readBytes())
                2 -> fromCache = reader.readVarint() != 0L
                3 -> simplified = reader.readVarint() != 0L
                4 -> elapsedMicros = reader.readVarint()
                5 -> errorMessage = reader.readString()
                else -> reader.skip(wireType)
            }
        }
        val source = when {
            simplified -> RouteSource.OFFLINE_FALLBACK
            fromCache -> RouteSource.CACHE
            else -> RouteSource.SIDECAR
        }
        return RetrosynthesisResult(routes, source, simplified, elapsedMicros, errorMessage)
    }

    private fun encodeRoute(route: SynthesisRoute): ByteArray {
        val out = ByteArrayOutputStream()
        for (step in route.steps) writeBytes(out, 1, encodeStep(step))
        writeFixed64Field(out, 2, java.lang.Double.doubleToRawLongBits(route.heuristicCost))
        return out.toByteArray()
    }

    private fun decodeRoute(bytes: ByteArray): SynthesisRoute {
        val steps = mutableListOf<SynthesisStep>()
        var cost = 0.0
        val reader = WireReader(bytes)
        while (reader.hasMore()) {
            val tag = reader.readVarint().toInt()
            val field = tag ushr 3
            val wireType = tag and 0x7
            when (field) {
                1 -> steps += decodeStep(reader.readBytes())
                2 -> cost = java.lang.Double.longBitsToDouble(reader.readFixed64())
                else -> reader.skip(wireType)
            }
        }
        return SynthesisRoute(steps, cost)
    }

    private fun encodeStep(step: SynthesisStep): ByteArray {
        val out = ByteArrayOutputStream()
        writeString(out, 1, step.ruleId)
        for (r in step.reactantSmiles) writeString(out, 2, r)
        for (p in step.productSmiles) writeString(out, 3, p)
        writeString(out, 4, step.equation)
        return out.toByteArray()
    }

    private fun decodeStep(bytes: ByteArray): SynthesisStep {
        var ruleId = ""
        val reactants = mutableListOf<String>()
        val products = mutableListOf<String>()
        var equation = ""
        val reader = WireReader(bytes)
        while (reader.hasMore()) {
            val tag = reader.readVarint().toInt()
            val field = tag ushr 3
            val wireType = tag and 0x7
            when (field) {
                1 -> ruleId = reader.readString()
                2 -> reactants += reader.readString()
                3 -> products += reader.readString()
                4 -> equation = reader.readString()
                else -> reader.skip(wireType)
            }
        }
        return SynthesisStep(ruleId, reactants, products, equation)
    }

    fun writeFrame(out: DataOutputStream, payload: ByteArray) {
        out.writeInt(payload.size)
        out.write(payload)
        out.flush()
    }

    fun readFrame(input: DataInputStream): ByteArray {
        val len = input.readInt()
        require(len in 1..MAX_FRAME_BYTES) { "Invalid sidecar frame length: $len" }
        val buf = ByteArray(len)
        input.readFully(buf)
        return buf
    }

    private fun writeVarint(out: ByteArrayOutputStream, value: Long) {
        var v = value
        while ((v and 0x7FL.inv()) != 0L) {
            out.write(((v.toInt() and 0x7F) or 0x80))
            v = v ushr 7
        }
        out.write(v.toInt() and 0x7F)
    }

    private fun writeVarintField(out: ByteArrayOutputStream, field: Int, value: Long) {
        writeVarint(out, ((field shl 3) or 0).toLong())
        writeVarint(out, value)
    }

    private fun writeFixed64Field(out: ByteArrayOutputStream, field: Int, bits: Long) {
        writeVarint(out, ((field shl 3) or 1).toLong())
        for (shift in 0 until 64 step 8) {
            out.write(((bits ushr shift) and 0xFFL).toInt())
        }
    }

    private fun writeBytes(out: ByteArrayOutputStream, field: Int, data: ByteArray) {
        writeVarint(out, ((field shl 3) or 2).toLong())
        writeVarint(out, data.size.toLong())
        out.write(data)
    }

    private fun writeString(out: ByteArrayOutputStream, field: Int, text: String) {
        writeBytes(out, field, text.toByteArray(StandardCharsets.UTF_8))
    }

    private class WireReader(private val buf: ByteArray) {
        private var pos = 0
        fun hasMore(): Boolean = pos < buf.size
        fun readVarint(): Long {
            var result = 0L
            var shift = 0
            while (pos < buf.size) {
                val b = buf[pos++].toInt() and 0xFF
                result = result or ((b and 0x7F).toLong() shl shift)
                if ((b and 0x80) == 0) return result
                shift += 7
            }
            throw IllegalArgumentException("Truncated varint in sidecar frame")
        }
        fun readFixed64(): Long {
            var result = 0L
            for (shift in 0 until 64 step 8) {
                result = result or ((buf[pos++].toLong() and 0xFFL) shl shift)
            }
            return result
        }
        fun readBytes(): ByteArray {
            val len = readVarint().toInt()
            val slice = buf.copyOfRange(pos, pos + len)
            pos += len
            return slice
        }
        fun readString(): String = String(readBytes(), StandardCharsets.UTF_8)
        fun skip(wireType: Int) {
            when (wireType) {
                0 -> readVarint()
                1 -> pos += 8
                2 -> pos += readVarint().toInt()
                5 -> pos += 4
                else -> throw IllegalArgumentException("Unsupported wire type: $wireType")
            }
        }
    }
}

/**
 * Loopback TCP retrosynthesis sidecar server (1:1 Kotlin counterpart to sidecar/go/main.go).
 * Runs in an isolated daemon thread and can be stopped/killed at any time to verify fault isolation.
 */
class RetrosynthesisSidecarServer @JvmOverloads constructor(
    private val solver: RetrosynthesisSolver = RetrosynthesisSolver(),
    port: Int = 0,
) : AutoCloseable {
    private val serverSocket = ServerSocket(port, 16, InetAddress.getLoopbackAddress())
    private val running = AtomicBoolean(true)
    val localPort: Int get() = serverSocket.localPort
    val isRunning: Boolean get() = running.get() && !serverSocket.isClosed

    private val acceptThread = Thread({
        while (running.get() && !serverSocket.isClosed) {
            try {
                val client = serverSocket.accept()
                client.tcpNoDelay = true
                handleClient(client)
            } catch (_: Exception) {
                if (!running.get()) break
            }
        }
    }, "chemmod-retrosynthesis-sidecar").apply {
        isDaemon = true
        start()
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            val input = DataInputStream(s.getInputStream())
            val output = DataOutputStream(s.getOutputStream())
            val reqBytes = RetrosynthesisProtocol.readFrame(input)
            val request = RetrosynthesisProtocol.decodeRequest(reqBytes)
            val response = solver.plan(request)
            val resBytes = RetrosynthesisProtocol.encodeResponse(response)
            RetrosynthesisProtocol.writeFrame(output, resBytes)
        }
    }

    override fun close() {
        running.set(false)
        runCatching { serverSocket.close() }
        acceptThread.join(500)
    }
}

/**
 * Fault-isolated retrosynthesis client (plan 5.1 + 5.2 + 5.3).
 * Queries the TCP sidecar with bounded timeouts; if the sidecar is unavailable, dead, or slow,
 * automatically falls back to [fallbackSolver.planLastStepFallback] without ever throwing into
 * world ticks or GUI rendering.
 */
class RetrosynthesisSidecarClient @JvmOverloads constructor(
    private val host: String = "127.0.0.1",
    private val port: Int = 50051,
    private val connectTimeoutMillis: Int = 250,
    private val readTimeoutMillis: Int = 1500,
    private val fallbackSolver: RetrosynthesisSolver = RetrosynthesisSolver(),
) {
    /** Query sidecar; on any transport/protocol fault, return 5.2 offline fallback seamlessly. */
    fun plan(request: RetrosynthesisRequest): RetrosynthesisResult {
        val startNs = System.nanoTime()
        return try {
            Socket().use { socket ->
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(host, port), connectTimeoutMillis)
                socket.soTimeout = readTimeoutMillis.coerceAtMost(request.timeoutMillis.coerceAtLeast(100))
                val output = DataOutputStream(socket.getOutputStream())
                val input = DataInputStream(socket.getInputStream())
                RetrosynthesisProtocol.writeFrame(output, RetrosynthesisProtocol.encodeRequest(request))
                val responseBytes = RetrosynthesisProtocol.readFrame(input)
                val decoded = RetrosynthesisProtocol.decodeResponse(responseBytes)
                decoded.copy(elapsedMicros = (System.nanoTime() - startNs) / 1000L)
            }
        } catch (_: Exception) {
            // Fault isolation: sidecar dead/killed/unreachable -> fall back to 5.2 single-step heuristic
            fallbackSolver.planLastStepFallback(request)
        }
    }
}
