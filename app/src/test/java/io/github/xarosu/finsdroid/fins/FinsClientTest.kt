/*
 * FINSDroid Link
 * Copyright (C) 2026 X. Rodriguez
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.xarosu.finsdroid.fins

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.ByteBuffer
import kotlin.concurrent.thread

class FinsClientTest {

    private var now = 1_000_000L
    private val sim = FinsSimulatorTransport { now }
    private val client = FinsClient(sim)

    private fun addr(s: String) = FinsAddress.parse(s)!!

    @Test
    fun writeAndReadWords() = runBlocking<Unit> {
        client.open()
        client.writeWords(addr("D100"), intArrayOf(1, 2, 0xFFFF))
        assertArrayEquals(intArrayOf(1, 2, 0xFFFF), client.readWords(addr("D100"), 3))
    }

    @Test
    fun largeReadsAreSplitIntoFrames() = runBlocking<Unit> {
        val frames = mutableListOf<ByteArray>()
        val c = FinsClient(sim) { sent, f -> if (sent) frames += f }
        c.open()
        val values = IntArray(120) { it * 3 }
        c.writeWords(addr("D1000"), values)
        frames.clear()
        assertArrayEquals(values, c.readWords(addr("D1000"), 120))
        assertEquals(3, frames.size) // 50 + 50 + 20
    }

    @Test
    fun writeAndReadBits() = runBlocking<Unit> {
        client.open()
        client.writeBit(addr("H10.03"), true)
        assertTrue(client.readBit(addr("H10.03")))
        assertEquals(0x0008, client.readWords(addr("H10"), 1)[0])
        client.writeBit(addr("H10.03"), false)
        assertFalse(client.readBit(addr("H10.03")))
    }

    @Test
    fun simulatorLiveValues() = runBlocking<Unit> {
        client.open()
        now += 3_000
        assertEquals(3, client.readWords(addr("D0"), 1)[0])
        assertTrue(client.readBit(addr("W0.00")))
        now += 1_000
        assertFalse(client.readBit(addr("W0.00")))
    }

    @Test
    fun outOfRangeGivesEndCode() = runBlocking<Unit> {
        client.open()
        try {
            client.readWords(addr("W511"), 2)
            fail("Debería fallar")
        } catch (e: FinsEndCodeException) {
            assertEquals(0x1103, e.endCode)
        }
    }

    @Test
    fun plcInformation() = runBlocking<Unit> {
        client.open()
        assertEquals("FINSDroid SIM", client.readControllerInfo().model)
        assertEquals(PlcMode.RUN, client.readStatus().mode)
        assertTrue(client.readClock().matches(Regex("""20\d\d-\d\d-\d\d \d\d:\d\d:\d\d""")))
    }

    /** Servidor FINS/TCP mínimo en localhost que responde con el simulador. */
    @Test
    fun tcpHandshakeAndFrames() = runBlocking<Unit> {
        val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        val backend = FinsSimulatorTransport().apply { open() }
        val serverThread = thread {
            server.accept().use { s ->
                val input = DataInputStream(s.getInputStream())
                val out = s.getOutputStream()
                // Saludo: 20 bytes, longitud 12, comando 0, nodo pedido 0.
                val hello = ByteArray(20).also { input.readFully(it) }
                val hb = ByteBuffer.wrap(hello)
                check(String(hello, 0, 4) == "FINS")
                hb.position(4)
                check(hb.int == 12 && hb.int == 0 && hb.int == 0 && hb.int == 0)
                // Respuesta: cliente nodo 10, servidor nodo 1.
                out.write(
                    ByteBuffer.allocate(24).put("FINS".toByteArray())
                        .putInt(16).putInt(1).putInt(0).putInt(10).putInt(1).array()
                )
                repeat(2) {
                    val head = ByteArray(8).also { input.readFully(it) }
                    val len = ByteBuffer.wrap(head, 4, 4).int
                    val body = ByteArray(len).also { input.readFully(it) }
                    val bb = ByteBuffer.wrap(body)
                    check(bb.int == 2 && bb.int == 0)
                    val frame = body.copyOfRange(8, body.size)
                    check(frame[4].toInt() == 1 && frame[7].toInt() == 10) // DA1 = 1, SA1 = 10
                    val reply = backend.exchange(frame, FinsFrame.sidOf(frame))
                    out.write(FinsTcpTransport.buildTcpMessage(2, reply))
                }
            }
        }
        val tcp = FinsTcpTransport(FinsSocketOptions("127.0.0.1", server.localPort, timeoutMs = 3000))
        val c = FinsClient(tcp)
        c.open()
        assertEquals(FinsNodes(da1 = 1, sa1 = 10), c.nodes)
        c.writeWords(addr("D200"), intArrayOf(1234))
        assertEquals(1234, c.readWords(addr("D200"), 1)[0])
        c.close()
        serverThread.join(3000)
        server.close()
    }
}
