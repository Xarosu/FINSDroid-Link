/*
 * FINSDroid Link
 * Copyright (C) 2026 X. Rodriguez
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.xarosu.finsdroid.fins

import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer

/**
 * Transporte de tramas FINS. Las implementaciones son bloqueantes:
 * llámalas desde un hilo de E/S (ver [FinsClient]).
 */
interface FinsTransport {
    /** Nodos FINS que se usan en las tramas. Válido tras [open]. */
    val nodes: FinsNodes

    /** true mientras la conexión esté abierta. */
    val isOpen: Boolean

    /** Abre la conexión (y en TCP hace el intercambio de nodos). */
    fun open()

    /** Envía una trama de comando y devuelve la trama de respuesta con el mismo SID. */
    fun exchange(command: ByteArray, sid: Int): ByteArray

    fun close()
}

/**
 * Opciones comunes de conexión.
 *
 * @property bindSocket permite asociar el socket a una red concreta de Android
 *   (por ejemplo, el adaptador USB-Ethernet) antes de conectar.
 */
data class FinsSocketOptions(
    val host: String,
    val port: Int = 9600,
    val timeoutMs: Int = 2000,
    val bindSocket: ((Socket) -> Unit)? = null,
    val bindDatagramSocket: ((DatagramSocket) -> Unit)? = null,
)

/**
 * FINS/TCP. Cada mensaje lleva una cabecera de 16 bytes:
 * ```
 * "FINS" | longitud (desde el comando) | comando | código de error | datos
 * ```
 * Comandos: 0 = envío de nodo (cliente→PLC), 1 = respuesta de nodo (PLC→cliente),
 * 2 = trama FINS, 3 = notificación de error.
 *
 * @param requestedClientNode nodo FINS que pide el cliente; 0 = que lo asigne el PLC.
 */
class FinsTcpTransport(
    private val options: FinsSocketOptions,
    private val requestedClientNode: Int = 0,
) : FinsTransport {

    private var socket: Socket? = null
    private var input: DataInputStream? = null
    private var output: OutputStream? = null
    private var _nodes: FinsNodes? = null

    override val nodes: FinsNodes
        get() = _nodes ?: throw FinsException("Not connected")

    override val isOpen: Boolean get() = socket != null

    override fun open() {
        close()
        try {
            val s = Socket()
            options.bindSocket?.invoke(s)
            s.connect(InetSocketAddress(options.host, options.port), options.timeoutMs)
            s.soTimeout = options.timeoutMs
            s.tcpNoDelay = true
            socket = s
            input = DataInputStream(s.getInputStream())
            output = s.getOutputStream()
            handshake()
        } catch (e: FinsException) {
            close(); throw e
        } catch (e: IOException) {
            close(); throw FinsException("Cannot connect to ${options.host}:${options.port}: ${e.message}", e)
        }
    }

    private fun handshake() {
        write(buildTcpMessage(CMD_NODE_ADDRESS_CLIENT, intToBytes(requestedClientNode)))
        val (command, error, data) = readTcpMessage()
        if (error != 0) throw FinsTcpException(error)
        if (command != CMD_NODE_ADDRESS_SERVER || data.size < 8) {
            throw FinsException("Unexpected FINS/TCP node address response (command $command)")
        }
        val buffer = ByteBuffer.wrap(data)
        val clientNode = buffer.int
        val serverNode = buffer.int
        _nodes = FinsNodes(da1 = serverNode, sa1 = clientNode)
    }

    override fun exchange(command: ByteArray, sid: Int): ByteArray {
        if (socket == null) throw FinsException("Not connected")
        try {
            write(buildTcpMessage(CMD_FINS_FRAME, command))
            // Descarta respuestas atrasadas de comandos anteriores (SID distinto).
            repeat(MAX_STALE_FRAMES) {
                val (cmd, error, data) = readTcpMessage()
                when (cmd) {
                    CMD_FINS_FRAME -> if (data.size > 9 && FinsFrame.sidOf(data) == sid) return data
                    CMD_ERROR_NOTIFICATION -> throw FinsTcpException(error)
                    else -> throw FinsException("Unexpected FINS/TCP message (command $cmd)")
                }
            }
            throw FinsException("No response with SID $sid")
        } catch (e: SocketTimeoutException) {
            close(); throw FinsException("Timeout (${options.timeoutMs} ms)", e)
        } catch (e: FinsException) {
            if (e is FinsTcpException) close()
            throw e
        } catch (e: IOException) {
            close(); throw FinsException("Connection lost: ${e.message}", e)
        }
    }

    override fun close() {
        try { socket?.close() } catch (_: IOException) { }
        socket = null
        input = null
        output = null
        _nodes = null
    }

    private fun write(bytes: ByteArray) {
        val out = output ?: throw FinsException("Not connected")
        out.write(bytes)
        out.flush()
    }

    /** Lee un mensaje completo y devuelve (comando, código de error, datos). */
    private fun readTcpMessage(): Triple<Int, Int, ByteArray> {
        val inp = input ?: throw FinsException("Not connected")
        val header = ByteArray(8)
        inp.readFully(header)
        if (String(header, 0, 4, Charsets.US_ASCII) != MAGIC) {
            throw FinsException("Invalid FINS/TCP header: ${FinsFrame.toHex(header)}")
        }
        val length = ByteBuffer.wrap(header, 4, 4).int
        if (length < 8 || length > MAX_LENGTH) throw FinsException("Invalid FINS/TCP length: $length")
        val body = ByteArray(length)
        inp.readFully(body)
        val buffer = ByteBuffer.wrap(body)
        val command = buffer.int
        val error = buffer.int
        return Triple(command, error, body.copyOfRange(8, body.size))
    }

    companion object {
        const val MAGIC = "FINS"
        const val CMD_NODE_ADDRESS_CLIENT = 0
        const val CMD_NODE_ADDRESS_SERVER = 1
        const val CMD_FINS_FRAME = 2
        const val CMD_ERROR_NOTIFICATION = 3
        private const val MAX_LENGTH = 8 + 2020
        private const val MAX_STALE_FRAMES = 4

        /** Mensaje FINS/TCP: "FINS", longitud (8 + datos), comando, error 0, datos. */
        fun buildTcpMessage(command: Int, data: ByteArray): ByteArray =
            ByteBuffer.allocate(16 + data.size)
                .put(MAGIC.toByteArray(Charsets.US_ASCII))
                .putInt(8 + data.size)
                .putInt(command)
                .putInt(0)
                .put(data)
                .array()

        private fun intToBytes(v: Int): ByteArray = ByteBuffer.allocate(4).putInt(v).array()
    }
}

/**
 * FINS/UDP. Las tramas van sin cabecera adicional; los nodos se fijan a mano:
 * el del PLC suele coincidir con el último número de su IP, y el PLC responde
 * al nodo de origen (SA1) que indicamos.
 */
class FinsUdpTransport(
    private val options: FinsSocketOptions,
    plcNode: Int,
    clientNode: Int,
) : FinsTransport {

    override val nodes = FinsNodes(da1 = plcNode, sa1 = clientNode)
    private var socket: DatagramSocket? = null

    override val isOpen: Boolean get() = socket != null

    override fun open() {
        close()
        try {
            val s = DatagramSocket()
            options.bindDatagramSocket?.invoke(s)
            s.soTimeout = options.timeoutMs
            s.connect(InetSocketAddress(options.host, options.port))
            socket = s
        } catch (e: IOException) {
            close(); throw FinsException("Cannot open UDP to ${options.host}:${options.port}: ${e.message}", e)
        }
    }

    override fun exchange(command: ByteArray, sid: Int): ByteArray {
        val s = socket ?: throw FinsException("Not connected")
        try {
            s.send(DatagramPacket(command, command.size))
            val buffer = ByteArray(2048)
            repeat(MAX_STALE_FRAMES) {
                val packet = DatagramPacket(buffer, buffer.size)
                s.receive(packet)
                val frame = buffer.copyOf(packet.length)
                if (frame.size > 9 && FinsFrame.sidOf(frame) == sid) return frame
            }
            throw FinsException("No response with SID $sid")
        } catch (e: SocketTimeoutException) {
            throw FinsException("No answer from the PLC in ${options.timeoutMs} ms (check IP, FINS nodes and that FINS/UDP is enabled)", e)
        } catch (e: IOException) {
            throw FinsException("UDP network error: ${e.message}", e)
        }
    }

    override fun close() {
        socket?.close()
        socket = null
    }

    private companion object {
        const val MAX_STALE_FRAMES = 4
    }
}
