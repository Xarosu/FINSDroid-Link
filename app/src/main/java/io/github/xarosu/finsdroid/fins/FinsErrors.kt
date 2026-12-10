/*
 * FINSDroid Link
 * Copyright (C) 2026 X. Rodriguez
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.xarosu.finsdroid.fins

/** Error de comunicación FINS (red, trama inválida o código de fin distinto de 0). */
open class FinsException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** El PLC respondió con un código de fin (end code) de error. */
class FinsEndCodeException(val endCode: Int) :
    FinsException("FINS 0x%04X: %s".format(endCode, FinsEndCode.describe(endCode)))

/** Error en la cabecera FINS/TCP (saludo de nodos o notificación de error). */
class FinsTcpException(val errorCode: Int) :
    FinsException("FINS/TCP 0x%08X: %s".format(errorCode, FinsEndCode.describeTcp(errorCode)))

/**
 * Códigos de fin (MRES/SRES) de las respuestas FINS.
 *
 * El bit 7 del MRES indica error de relé de red y los bits 6 y 7 del SRES
 * indican error no fatal / fatal en el PLC. No son errores del comando,
 * así que se enmascaran antes de comprobar el resultado.
 */
object FinsEndCode {
    const val NORMAL = 0x0000

    /** Quita los flags de relé y de error del PLC: 0x0040 → 0x0000. */
    fun mask(raw: Int): Int = raw and 0x7F3F

    /** true si el comando se ejecutó correctamente (ignorando los flags de error del PLC). */
    fun isSuccess(raw: Int): Boolean = mask(raw) == NORMAL

    /** true si el PLC tiene un error no fatal (bit 6 del SRES). */
    fun plcNonFatalError(raw: Int): Boolean = (raw and 0x0040) != 0

    /** true si el PLC tiene un error fatal (bit 7 del SRES). */
    fun plcFatalError(raw: Int): Boolean = (raw and 0x0080) != 0

    fun describe(raw: Int): String = CODES[mask(raw)] ?: "Unknown code"

    fun describeTcp(code: Int): String = TCP_CODES[code] ?: "Unknown error"

    private val CODES = mapOf(
        0x0000 to "Normal completion",
        0x0001 to "Service canceled",
        0x0101 to "Local node not in network",
        0x0102 to "Token timeout",
        0x0103 to "Retries failed",
        0x0104 to "Too many send frames",
        0x0105 to "Node address range error",
        0x0106 to "Node address duplication",
        0x0201 to "Destination node not in network",
        0x0202 to "Unit missing",
        0x0203 to "Third node missing",
        0x0204 to "Destination node busy",
        0x0205 to "Response timeout",
        0x0301 to "Communications controller error",
        0x0302 to "CPU Unit error",
        0x0303 to "Controller error",
        0x0304 to "Unit number error",
        0x0401 to "Undefined command",
        0x0402 to "Not supported by model/version",
        0x0501 to "Destination address setting error",
        0x0502 to "No routing tables",
        0x0503 to "Routing table error",
        0x0504 to "Too many relays",
        0x1001 to "Command too long",
        0x1002 to "Command too short",
        0x1003 to "Elements/data don't match",
        0x1004 to "Command format error",
        0x1005 to "Header error",
        0x1101 to "Area classification missing",
        0x1102 to "Access size error",
        0x1103 to "Address range error",
        0x1104 to "Address range exceeded",
        0x1106 to "Program missing",
        0x1109 to "Relational error",
        0x110A to "Duplicate data access",
        0x110B to "Response too long",
        0x110C to "Parameter error",
        0x2002 to "Read not possible: protected",
        0x2003 to "Read not possible: table missing",
        0x2004 to "Read not possible: data missing",
        0x2005 to "Read not possible: program missing",
        0x2006 to "Read not possible: file missing",
        0x2007 to "Read not possible: data mismatch",
        0x2101 to "Write not possible: read only",
        0x2102 to "Write not possible: protected",
        0x2103 to "Write not possible: cannot register",
        0x2105 to "Write not possible: program missing",
        0x2106 to "Write not possible: file missing",
        0x2107 to "Write not possible: file name already exists",
        0x2108 to "Write not possible: cannot change",
        0x2201 to "Not possible during execution",
        0x2202 to "Not possible while running",
        0x2203 to "Wrong PLC mode (PROGRAM)",
        0x2204 to "Wrong PLC mode (DEBUG)",
        0x2205 to "Wrong PLC mode (MONITOR)",
        0x2206 to "Wrong PLC mode (RUN)",
        0x2207 to "Specified node not polling node",
        0x2208 to "Step cannot be executed",
        0x2301 to "File device missing",
        0x2302 to "Memory missing",
        0x2303 to "Clock missing",
        0x2401 to "Cannot start/stop: table missing",
        0x2601 to "No protection",
        0x2602 to "Incorrect password",
        0x2604 to "Protected",
        0x2605 to "Service already executing",
        0x2606 to "Service stopped",
        0x2607 to "No execution right",
        0x2608 to "Settings not complete",
        0x2609 to "Necessary items not set",
        0x260A to "Number already defined",
        0x260B to "Error will not clear",
        0x3001 to "No access right",
        0x4001 to "Service aborted",
    )

    private val TCP_CODES = mapOf(
        0x00 to "Normal",
        0x01 to "Header is not 'FINS'",
        0x02 to "Data length too long",
        0x03 to "Command not supported",
        0x20 to "All connections are in use",
        0x21 to "Specified node already connected",
        0x23 to "Client FINS node address out of range",
        0x24 to "Client and server use the same FINS node address",
        0x25 to "All node addresses available for allocation are in use",
    )
}
