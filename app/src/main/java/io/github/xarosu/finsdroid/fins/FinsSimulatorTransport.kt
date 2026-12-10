/*
 * FINSDroid Link
 * Copyright (C) 2026 X. Rodriguez
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.xarosu.finsdroid.fins

import java.util.Calendar

/**
 * PLC simulado en memoria, para probar la app sin hardware.
 *
 * Responde a los mismos comandos que usa [FinsClient] con tramas FINS reales
 * (el registro de tramas muestra lo mismo que con un PLC). Para que haya algo
 * que ver en la tabla de monitorización:
 * - D0 cuenta los segundos desde que se abrió el simulador.
 * - W0.00 cambia de estado cada segundo.
 */
class FinsSimulatorTransport(
    private val clock: () -> Long = System::currentTimeMillis,
) : FinsTransport {

    override val nodes = FinsNodes(da1 = PLC_NODE, sa1 = CLIENT_NODE)

    private val memory: Map<FinsArea, IntArray> = mapOf(
        FinsArea.CIO to IntArray(6144),
        FinsArea.WR to IntArray(512),
        FinsArea.HR to IntArray(1536),
        FinsArea.AR to IntArray(960),
        FinsArea.DM to IntArray(32768),
    )
    private var startedAt = 0L
    private var open = false

    override val isOpen: Boolean get() = open

    override fun open() {
        startedAt = clock()
        open = true
    }

    override fun close() {
        open = false
    }

    /** Valor actual de una palabra (para tests). */
    fun peek(area: FinsArea, word: Int): Int {
        updateLiveValues()
        return memory.getValue(area)[word]
    }

    override fun exchange(command: ByteArray, sid: Int): ByteArray {
        if (!open) throw FinsException("Not connected")
        if (command.size < 12) throw FinsException("Frame too short")
        updateLiveValues()
        val cmd = ((command[10].toInt() and 0xFF) shl 8) or (command[11].toInt() and 0xFF)
        val params = command.copyOfRange(12, command.size)
        return when (cmd) {
            FinsFrame.MEMORY_AREA_READ -> memoryRead(command, params)
            FinsFrame.MEMORY_AREA_WRITE -> memoryWrite(command, params)
            FinsFrame.CONTROLLER_DATA_READ -> respond(command, 0, controllerData())
            FinsFrame.CONTROLLER_STATUS_READ -> respond(command, 0, statusData())
            FinsFrame.CLOCK_READ -> respond(command, 0, clockData())
            else -> respond(command, 0x0401) // comando no definido
        }
    }

    private fun updateLiveValues() {
        val seconds = ((clock() - startedAt) / 1000).toInt()
        memory.getValue(FinsArea.DM)[0] = seconds and 0xFFFF
        val w0 = memory.getValue(FinsArea.WR)
        w0[0] = if (seconds % 2 == 0) w0[0] and 0xFFFE else w0[0] or 0x0001
    }

    private data class Target(val area: FinsArea, val isBit: Boolean)

    private fun target(code: Byte): Target? {
        FinsArea.entries.forEach {
            if (it.wordCode == code) return Target(it, false)
            if (it.bitCode == code) return Target(it, true)
        }
        return null
    }

    private fun memoryRead(command: ByteArray, p: ByteArray): ByteArray {
        if (p.size != 6) return respond(command, if (p.size < 6) 0x1002 else 0x1001)
        val t = target(p[0]) ?: return respond(command, 0x1101)
        val word = u16(p, 1)
        val bit = p[3].toInt() and 0xFF
        val count = u16(p, 4)
        val mem = memory.getValue(t.area)
        return if (!t.isBit) {
            if (count == 0 || word + count > mem.size) return respond(command, 0x1103)
            respond(command, 0, FinsFrame.wordsToBytes(mem.copyOfRange(word, word + count)))
        } else {
            if (bit > 15 || count == 0 || word * 16 + bit + count > mem.size * 16) return respond(command, 0x1103)
            val data = ByteArray(count) { i ->
                val abs = word * 16 + bit + i
                ((mem[abs / 16] shr (abs % 16)) and 1).toByte()
            }
            respond(command, 0, data)
        }
    }

    private fun memoryWrite(command: ByteArray, p: ByteArray): ByteArray {
        if (p.size < 6) return respond(command, 0x1002)
        val t = target(p[0]) ?: return respond(command, 0x1101)
        val word = u16(p, 1)
        val bit = p[3].toInt() and 0xFF
        val count = u16(p, 4)
        val data = p.copyOfRange(6, p.size)
        val mem = memory.getValue(t.area)
        if (!t.isBit) {
            if (data.size != count * 2) return respond(command, 0x1003)
            if (count == 0 || word + count > mem.size) return respond(command, 0x1103)
            FinsFrame.bytesToWords(data).copyInto(mem, word)
        } else {
            if (data.size != count) return respond(command, 0x1003)
            if (bit > 15 || count == 0 || word * 16 + bit + count > mem.size * 16) return respond(command, 0x1103)
            for (i in 0 until count) {
                val abs = word * 16 + bit + i
                val mask = 1 shl (abs % 16)
                val idx = abs / 16
                mem[idx] = if ((data[i].toInt() and 1) == 1) mem[idx] or mask else mem[idx] and mask.inv()
            }
        }
        return respond(command, 0)
    }

    private fun controllerData(): ByteArray =
        field("FINSDroid SIM", 20) + field("V1.00", 20)

    private fun statusData(): ByteArray =
        byteArrayOf(0x01, 0x04) + ByteArray(24) // en marcha, modo RUN, sin errores

    private fun clockData(): ByteArray {
        val c = Calendar.getInstance().apply { timeInMillis = clock() }
        fun bcd(v: Int) = (((v / 10) shl 4) or (v % 10)).toByte()
        return byteArrayOf(
            bcd(c.get(Calendar.YEAR) % 100), bcd(c.get(Calendar.MONTH) + 1), bcd(c.get(Calendar.DAY_OF_MONTH)),
            bcd(c.get(Calendar.HOUR_OF_DAY)), bcd(c.get(Calendar.MINUTE)), bcd(c.get(Calendar.SECOND)),
            bcd(c.get(Calendar.DAY_OF_WEEK) - 1),
        )
    }

    /** Respuesta: cabecera con origen y destino intercambiados, MRC/SRC, código de fin y datos. */
    private fun respond(command: ByteArray, endCode: Int, data: ByteArray = ByteArray(0)): ByteArray {
        val h = command
        val header = byteArrayOf(
            0xC0.toByte(), 0x00, FinsFrame.GCT.toByte(),
            h[6], h[7], h[8],   // DNA/DA1/DA2 = origen del comando
            h[3], h[4], h[5],   // SNA/SA1/SA2 = destino del comando
            h[9], h[10], h[11], // SID, MRC, SRC
            (endCode shr 8).toByte(), endCode.toByte(),
        )
        return header + data
    }

    private fun u16(b: ByteArray, i: Int) = ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF)

    private fun field(text: String, size: Int): ByteArray =
        text.toByteArray(Charsets.US_ASCII).copyOf(size).also { arr ->
            for (i in text.length until size) arr[i] = 0x20
        }

    companion object {
        const val PLC_NODE = 1
        const val CLIENT_NODE = 2
    }
}
