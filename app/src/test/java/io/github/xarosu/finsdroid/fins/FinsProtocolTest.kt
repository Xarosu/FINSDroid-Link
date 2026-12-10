/*
 * FINSDroid Link
 * Copyright (C) 2026 X. Rodriguez
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.xarosu.finsdroid.fins

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FinsProtocolTest {

    private fun hex(s: String): ByteArray =
        s.split(" ").filter { it.isNotBlank() }.map { it.toInt(16).toByte() }.toByteArray()

    // ---- Direcciones ----

    @Test
    fun parseWordAddresses() {
        assertEquals(FinsAddress(FinsArea.DM, 100), FinsAddress.parse("D100"))
        assertEquals(FinsAddress(FinsArea.DM, 100), FinsAddress.parse(" dm 100 "))
        assertEquals(FinsAddress(FinsArea.WR, 10), FinsAddress.parse("w10"))
        assertEquals(FinsAddress(FinsArea.HR, 5), FinsAddress.parse("HR5"))
        assertEquals(FinsAddress(FinsArea.AR, 448), FinsAddress.parse("A448"))
        assertEquals(FinsAddress(FinsArea.CIO, 0), FinsAddress.parse("CIO0"))
        assertEquals(FinsAddress(FinsArea.CIO, 100), FinsAddress.parse("100"))
    }

    @Test
    fun parseBitAddresses() {
        assertEquals(FinsAddress(FinsArea.CIO, 0, 1), FinsAddress.parse("CIO0.01"))
        assertEquals(FinsAddress(FinsArea.CIO, 0, 1), FinsAddress.parse("0.01"))
        assertEquals(FinsAddress(FinsArea.WR, 10, 5), FinsAddress.parse("W10.5"))
        assertEquals(FinsAddress(FinsArea.HR, 5, 15), FinsAddress.parse("h5.15"))
    }

    @Test
    fun rejectInvalidAddresses() {
        assertNull(FinsAddress.parse(""))
        assertNull(FinsAddress.parse("X100"))
        assertNull(FinsAddress.parse("D"))
        assertNull(FinsAddress.parse("D100.16"))
        assertNull(FinsAddress.parse("D40000"))
        assertNull(FinsAddress.parse("D10.1.2"))
    }

    @Test
    fun formatAddresses() {
        assertEquals("D100", FinsAddress(FinsArea.DM, 100).toString())
        assertEquals("W10.05", FinsAddress(FinsArea.WR, 10, 5).toString())
        assertEquals("CIO0.01", FinsAddress(FinsArea.CIO, 0, 1).toString())
    }

    // ---- Tramas ----

    @Test
    fun buildReadD100Command() {
        // Ejemplo clásico: leer 1 palabra de D100, PLC nodo 1, cliente nodo 10, SID 0.
        val params = FinsFrame.memoryReadParams(FinsArea.DM.wordCode, 100, 0, 1)
        val frame = FinsFrame.command(FinsNodes(da1 = 1, sa1 = 10), 0, FinsFrame.MEMORY_AREA_READ, params)
        assertArrayEquals(hex("80 00 02 00 01 00 00 0A 00 00 01 01 82 00 64 00 00 01"), frame)
    }

    @Test
    fun buildWriteBitCommand() {
        // Poner a 1 el bit W10.05: área de bit WR = 0x31, 1 elemento, dato 01.
        val params = FinsFrame.memoryWriteParams(FinsArea.WR.bitCode, 10, 5, 1, byteArrayOf(1))
        val frame = FinsFrame.command(FinsNodes(da1 = 1, sa1 = 10), 7, FinsFrame.MEMORY_AREA_WRITE, params)
        assertArrayEquals(hex("80 00 02 00 01 00 00 0A 00 07 01 02 31 00 0A 05 00 01 01"), frame)
    }

    @Test
    fun parseReadResponse() {
        val reply = hex("C0 00 02 00 0A 00 00 01 00 05 01 01 00 00 01 23 FF FF")
        val r = FinsFrame.parseResponse(reply, 5, FinsFrame.MEMORY_AREA_READ)
        assertTrue(r.isSuccess)
        assertArrayEquals(intArrayOf(0x0123, 0xFFFF), FinsFrame.bytesToWords(r.data))
    }

    @Test(expected = FinsException::class)
    fun rejectWrongSid() {
        val reply = hex("C0 00 02 00 0A 00 00 01 00 06 01 01 00 00")
        FinsFrame.parseResponse(reply, 5, FinsFrame.MEMORY_AREA_READ)
    }

    @Test(expected = FinsException::class)
    fun rejectCommandFrameAsResponse() {
        val reply = hex("80 00 02 00 0A 00 00 01 00 05 01 01 00 00")
        FinsFrame.parseResponse(reply, 5, FinsFrame.MEMORY_AREA_READ)
    }

    @Test
    fun endCodeMasking() {
        assertTrue(FinsEndCode.isSuccess(0x0000))
        assertTrue(FinsEndCode.isSuccess(0x0040)) // error no fatal en el PLC, comando correcto
        assertTrue(FinsEndCode.plcNonFatalError(0x0040))
        assertFalse(FinsEndCode.isSuccess(0x1103))
        assertEquals("Address range error", FinsEndCode.describe(0x1103))
        assertEquals("Address range error", FinsEndCode.describe(0x1143))
    }

    @Test
    fun wordAndBcdConversions() {
        assertArrayEquals(hex("12 34 00 01"), FinsFrame.wordsToBytes(intArrayOf(0x1234, 1)))
        assertEquals(59, FinsFrame.bcdToInt(0x59))
        assertEquals(-1, FinsFrame.bcdToInt(0x5A))
        assertEquals("CP2E-N30", FinsFrame.asciiField("CP2E-N30    ".toByteArray(), 0, 20))
    }

    @Test
    fun tcpMessageLayout() {
        // Saludo de nodos: 20 bytes, longitud 12 (comando + error + nodo).
        assertArrayEquals(
            hex("46 49 4E 53 00 00 00 0C 00 00 00 00 00 00 00 00 00 00 00 00"),
            FinsTcpTransport.buildTcpMessage(FinsTcpTransport.CMD_NODE_ADDRESS_CLIENT, ByteArray(4)),
        )
        // Envío de trama: longitud = 8 + tamaño de la trama FINS.
        val msg = FinsTcpTransport.buildTcpMessage(FinsTcpTransport.CMD_FINS_FRAME, ByteArray(18))
        assertEquals(34, msg.size)
        assertArrayEquals(hex("46 49 4E 53 00 00 00 1A 00 00 00 02 00 00 00 00"), msg.copyOf(16))
    }
}
