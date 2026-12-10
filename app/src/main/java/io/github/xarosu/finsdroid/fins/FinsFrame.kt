/*
 * FINSDroid Link
 * Copyright (C) 2026 X. Rodriguez
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.xarosu.finsdroid.fins

/**
 * Direcciones FINS de origen y destino de una trama.
 *
 * En una red Ethernet simple todo es local: red 0 y unidad 0 (CPU).
 * Solo cambian los nodos: [da1] = nodo del PLC, [sa1] = nodo de este cliente.
 */
data class FinsNodes(
    val da1: Int,
    val sa1: Int,
    val dna: Int = 0,
    val da2: Int = 0,
    val sna: Int = 0,
    val sa2: Int = 0,
)

/** Respuesta FINS ya validada: código de fin y datos que siguen a él. */
class FinsResponse(val endCode: Int, val data: ByteArray) {
    val isSuccess: Boolean get() = FinsEndCode.isSuccess(endCode)

    /** Lanza [FinsEndCodeException] si el código de fin indica error. */
    fun requireSuccess(): FinsResponse {
        if (!isSuccess) throw FinsEndCodeException(endCode)
        return this
    }
}

/**
 * Construcción y lectura de tramas FINS (independiente del transporte TCP o UDP).
 *
 * Trama de comando:
 * ```
 * ICF RSV GCT DNA DA1 DA2 SNA SA1 SA2 SID | MRC SRC | parámetros…
 * ```
 * Trama de respuesta:
 * ```
 * ICF RSV GCT DNA DA1 DA2 SNA SA1 SA2 SID | MRC SRC | MRES SRES | datos…
 * ```
 */
object FinsFrame {
    const val HEADER_SIZE = 10
    const val ICF_COMMAND: Int = 0x80   // comando, respuesta requerida
    const val GCT: Int = 0x02           // número de gateways permitido

    // Códigos de comando (MRC, SRC)
    const val MEMORY_AREA_READ = 0x0101
    const val MEMORY_AREA_WRITE = 0x0102
    const val CONTROLLER_DATA_READ = 0x0501
    const val CONTROLLER_STATUS_READ = 0x0601
    const val CLOCK_READ = 0x0701

    /** Construye una trama de comando completa. [command] = MRC·256 + SRC. */
    fun command(nodes: FinsNodes, sid: Int, command: Int, params: ByteArray = ByteArray(0)): ByteArray {
        val header = byteArrayOf(
            ICF_COMMAND.toByte(), 0x00, GCT.toByte(),
            nodes.dna.toByte(), nodes.da1.toByte(), nodes.da2.toByte(),
            nodes.sna.toByte(), nodes.sa1.toByte(), nodes.sa2.toByte(),
            sid.toByte(),
            (command shr 8).toByte(), command.toByte(),
        )
        return header + params
    }

    /** SID (service ID) de una trama, de 0 a 255. */
    fun sidOf(frame: ByteArray): Int = frame[9].toInt() and 0xFF

    /**
     * Valida una trama de respuesta y extrae código de fin y datos.
     * Comprueba que sea respuesta, que el SID coincida y que el comando sea el enviado.
     */
    fun parseResponse(frame: ByteArray, expectedSid: Int, expectedCommand: Int): FinsResponse {
        if (frame.size < HEADER_SIZE + 4) {
            throw FinsException("Response too short (${frame.size} bytes)")
        }
        val icf = frame[0].toInt() and 0xFF
        if ((icf and 0x40) == 0) throw FinsException("Received frame is not a response (ICF=0x%02X)".format(icf))
        val sid = sidOf(frame)
        if (sid != expectedSid) throw FinsException("Unexpected SID $sid (expected $expectedSid)")
        val cmd = ((frame[10].toInt() and 0xFF) shl 8) or (frame[11].toInt() and 0xFF)
        if (cmd != expectedCommand) throw FinsException("Unexpected command 0x%04X (expected 0x%04X)".format(cmd, expectedCommand))
        val endCode = ((frame[12].toInt() and 0xFF) shl 8) or (frame[13].toInt() and 0xFF)
        return FinsResponse(endCode, frame.copyOfRange(HEADER_SIZE + 4, frame.size))
    }

    // ---- Parámetros de los comandos ----

    /** Memory Area Read (01 01): área, dirección (2 bytes), bit, número de elementos (2 bytes). */
    fun memoryReadParams(areaCode: Byte, word: Int, bit: Int, count: Int): ByteArray =
        byteArrayOf(
            areaCode,
            (word shr 8).toByte(), word.toByte(), bit.toByte(),
            (count shr 8).toByte(), count.toByte(),
        )

    /** Memory Area Write (01 02): igual que la lectura seguido de los datos. */
    fun memoryWriteParams(areaCode: Byte, word: Int, bit: Int, count: Int, data: ByteArray): ByteArray =
        memoryReadParams(areaCode, word, bit, count) + data

    // ---- Conversión de datos ----

    /** Palabras de 16 bits big-endian → valores sin signo (0…65535). */
    fun bytesToWords(data: ByteArray): IntArray =
        IntArray(data.size / 2) { i -> ((data[2 * i].toInt() and 0xFF) shl 8) or (data[2 * i + 1].toInt() and 0xFF) }

    /** Valores (se usan los 16 bits bajos) → bytes big-endian. */
    fun wordsToBytes(words: IntArray): ByteArray {
        val out = ByteArray(words.size * 2)
        words.forEachIndexed { i, w ->
            out[2 * i] = (w shr 8).toByte()
            out[2 * i + 1] = w.toByte()
        }
        return out
    }

    /** Byte BCD (0x59 → 59). Devuelve -1 si no es BCD válido. */
    fun bcdToInt(b: Byte): Int {
        val v = b.toInt() and 0xFF
        val hi = v shr 4
        val lo = v and 0x0F
        return if (hi > 9 || lo > 9) -1 else hi * 10 + lo
    }

    /** Texto ASCII de un campo de tamaño fijo, sin ceros ni espacios finales. */
    fun asciiField(data: ByteArray, offset: Int, length: Int): String {
        if (offset >= data.size) return ""
        val end = minOf(data.size, offset + length)
        return String(data, offset, end - offset, Charsets.US_ASCII).trimEnd('\u0000', ' ')
    }

    /** Trama en hexadecimal: "80 00 02 …". */
    fun toHex(bytes: ByteArray): String = bytes.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
}
