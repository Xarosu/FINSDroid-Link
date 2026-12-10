/*
 * FINSDroid Link
 * Copyright (C) 2026 X. Rodriguez
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.xarosu.finsdroid.fins

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Recibe una copia de cada trama enviada y recibida (para el registro de tramas). */
fun interface FinsFrameListener {
    fun onFrame(sent: Boolean, frame: ByteArray)
}

/** Modo de funcionamiento del PLC según Controller Status Read (06 01). */
enum class PlcMode { PROGRAM, MONITOR, RUN, UNKNOWN }

data class PlcStatus(
    val mode: PlcMode,
    val running: Boolean,
    val fatalError: Boolean,
    val nonFatalError: Boolean,
)

data class ControllerInfo(val model: String, val version: String)

/**
 * Cliente FINS de alto nivel. Serializa los comandos (uno cada vez) y
 * ejecuta la E/S en [Dispatchers.IO].
 */
class FinsClient(
    private val transport: FinsTransport,
    private val listener: FinsFrameListener? = null,
) {
    private val mutex = Mutex()
    private var sid = 0

    suspend fun open() = withContext(Dispatchers.IO) { mutex.withLock { transport.open() } }

    fun close() = transport.close()

    val nodes: FinsNodes get() = transport.nodes

    val isOpen: Boolean get() = transport.isOpen

    /** Envía un comando FINS y devuelve la respuesta validada (sin comprobar el código de fin). */
    suspend fun execute(command: Int, params: ByteArray = ByteArray(0)): FinsResponse =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                sid = (sid + 1) and 0xFF
                val frame = FinsFrame.command(transport.nodes, sid, command, params)
                listener?.onFrame(true, frame)
                val reply = transport.exchange(frame, sid)
                listener?.onFrame(false, reply)
                FinsFrame.parseResponse(reply, sid, command)
            }
        }

    // ---- Memoria ----

    /** Lee [count] palabras empezando en [address] (se ignora el bit). Valores 0…65535. */
    suspend fun readWords(address: FinsAddress, count: Int): IntArray {
        require(count in 1..MAX_WORDS_TOTAL) { "Word count out of range: $count" }
        val result = IntArray(count)
        var done = 0
        while (done < count) {
            val n = minOf(MAX_WORDS_PER_FRAME, count - done)
            val params = FinsFrame.memoryReadParams(address.area.wordCode, address.word + done, 0, n)
            val data = execute(FinsFrame.MEMORY_AREA_READ, params).requireSuccess().data
            val words = FinsFrame.bytesToWords(data)
            if (words.size < n) throw FinsException("Incomplete response: ${words.size} of $n words")
            words.copyInto(result, done, 0, n)
            done += n
        }
        return result
    }

    /** Escribe palabras empezando en [address] (se usan los 16 bits bajos de cada valor). */
    suspend fun writeWords(address: FinsAddress, values: IntArray) {
        require(values.size in 1..MAX_WORDS_TOTAL) { "Word count out of range: ${values.size}" }
        var done = 0
        while (done < values.size) {
            val n = minOf(MAX_WORDS_PER_FRAME, values.size - done)
            val bytes = FinsFrame.wordsToBytes(values.copyOfRange(done, done + n))
            val params = FinsFrame.memoryWriteParams(address.area.wordCode, address.word + done, 0, n, bytes)
            execute(FinsFrame.MEMORY_AREA_WRITE, params).requireSuccess()
            done += n
        }
    }

    /** Lee un bit. La dirección debe incluir bit (p. ej. W10.05). */
    suspend fun readBit(address: FinsAddress): Boolean {
        val bit = address.bit ?: throw IllegalArgumentException("Not a bit address: $address")
        val params = FinsFrame.memoryReadParams(address.area.bitCode, address.word, bit, 1)
        val data = execute(FinsFrame.MEMORY_AREA_READ, params).requireSuccess().data
        if (data.isEmpty()) throw FinsException("Empty response")
        return (data[0].toInt() and 0x01) == 1
    }

    /** Escribe un bit (1 byte por bit: 0x00 / 0x01). */
    suspend fun writeBit(address: FinsAddress, value: Boolean) {
        val bit = address.bit ?: throw IllegalArgumentException("Not a bit address: $address")
        val data = byteArrayOf(if (value) 0x01 else 0x00)
        val params = FinsFrame.memoryWriteParams(address.area.bitCode, address.word, bit, 1, data)
        execute(FinsFrame.MEMORY_AREA_WRITE, params).requireSuccess()
    }

    // ---- Información del PLC ----

    /** Controller Data Read (05 01) con parámetro 00: modelo y versión (20 bytes ASCII cada uno). */
    suspend fun readControllerInfo(): ControllerInfo {
        val data = execute(FinsFrame.CONTROLLER_DATA_READ, byteArrayOf(0x00)).requireSuccess().data
        return ControllerInfo(
            model = FinsFrame.asciiField(data, 0, 20),
            version = FinsFrame.asciiField(data, 20, 20),
        )
    }

    /** Controller Status Read (06 01): estado y modo de funcionamiento. */
    suspend fun readStatus(): PlcStatus {
        val response = execute(FinsFrame.CONTROLLER_STATUS_READ).requireSuccess()
        val data = response.data
        if (data.size < 2) throw FinsException("Status response too short")
        val mode = when (data[1].toInt() and 0xFF) {
            0x00 -> PlcMode.PROGRAM
            0x02 -> PlcMode.MONITOR
            0x04 -> PlcMode.RUN
            else -> PlcMode.UNKNOWN
        }
        return PlcStatus(
            mode = mode,
            running = (data[0].toInt() and 0x01) == 1,
            fatalError = FinsEndCode.plcFatalError(response.endCode),
            nonFatalError = FinsEndCode.plcNonFatalError(response.endCode),
        )
    }

    /** Clock Read (07 01): fecha y hora del PLC como "20AA-MM-DD hh:mm:ss". */
    suspend fun readClock(): String {
        val d = execute(FinsFrame.CLOCK_READ).requireSuccess().data
        if (d.size < 6) throw FinsException("Clock response too short")
        val v = IntArray(6) { FinsFrame.bcdToInt(d[it]) }
        if (v.any { it < 0 }) throw FinsException("Clock is not BCD: ${FinsFrame.toHex(d)}")
        return "20%02d-%02d-%02d %02d:%02d:%02d".format(v[0], v[1], v[2], v[3], v[4], v[5])
    }

    companion object {
        /**
         * Palabras por trama. Las CPU CS/CJ admiten bastantes más, pero en CP2E
         * se ha visto el error 0x110B (respuesta demasiado larga) con bloques grandes;
         * 50 es un valor seguro y las lecturas mayores se trocean solas.
         */
        const val MAX_WORDS_PER_FRAME = 50
        const val MAX_WORDS_TOTAL = 2000
    }
}
