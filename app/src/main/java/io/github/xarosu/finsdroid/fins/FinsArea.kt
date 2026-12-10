/*
 * FINSDroid Link
 * Copyright (C) 2026 X. Rodriguez
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.xarosu.finsdroid.fins

/**
 * Áreas de memoria de un PLC OMRON (serie CS/CJ/CP) accesibles por FINS.
 *
 * Cada área tiene dos códigos: uno para acceso por palabra (16 bits) y otro
 * para acceso por bit. Los códigos son los del manual de comandos FINS (W342).
 *
 * @property prefixes prefijos aceptados al escribir una dirección ("D", "DM"…).
 * @property label prefijo con el que se muestra la dirección.
 * @property wordCode código de área para lectura/escritura de palabras.
 * @property bitCode código de área para lectura/escritura de bits.
 */
enum class FinsArea(
    val prefixes: List<String>,
    val label: String,
    val wordCode: Byte,
    val bitCode: Byte,
) {
    CIO(listOf("CIO", "C", ""), "CIO", 0xB0.toByte(), 0x30),
    WR(listOf("W", "WR"), "W", 0xB1.toByte(), 0x31),
    HR(listOf("H", "HR"), "H", 0xB2.toByte(), 0x32),
    AR(listOf("A", "AR"), "A", 0xB3.toByte(), 0x33),
    DM(listOf("D", "DM"), "D", 0x82.toByte(), 0x02);

    companion object {
        /** Busca el área por su prefijo (sin distinguir mayúsculas). */
        fun fromPrefix(prefix: String): FinsArea? {
            val p = prefix.trim().uppercase()
            return entries.firstOrNull { p in it.prefixes }
        }
    }
}
