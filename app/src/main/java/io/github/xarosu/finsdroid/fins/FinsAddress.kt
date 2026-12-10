/*
 * FINSDroid Link
 * Copyright (C) 2026 X. Rodriguez
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.xarosu.finsdroid.fins

/**
 * Dirección de memoria FINS: área + palabra, y opcionalmente un bit.
 *
 * Formatos aceptados por [parse] (sin distinguir mayúsculas, espacios opcionales):
 * - Palabra: `D100`, `DM100`, `W10`, `H5`, `A448`, `CIO0`, `C0`, `0`
 * - Bit:     `D100.05`, `W10.5`, `H5.15`, `CIO0.01`, `0.01`
 *
 * Sin prefijo se entiende CIO, como en CX-Programmer.
 */
data class FinsAddress(
    val area: FinsArea,
    val word: Int,
    val bit: Int? = null,
) {
    init {
        require(word in 0..MAX_WORD) { "Word address out of range: $word" }
        require(bit == null || bit in 0..15) { "Bit out of range: $bit" }
    }

    val isBit: Boolean get() = bit != null

    /** Dirección de palabra que contiene este bit (o la misma si ya es palabra). */
    fun wordAddress(): FinsAddress = if (bit == null) this else copy(bit = null)

    override fun toString(): String =
        if (bit == null) "${area.label}$word" else "${area.label}$word.%02d".format(bit)

    companion object {
        const val MAX_WORD = 32767

        private val REGEX = Regex("""^\s*([A-Za-z]*)\s*(\d{1,5})(?:\.(\d{1,2}))?\s*$""")

        /** Devuelve la dirección o null si el texto no es válido. */
        fun parse(text: String): FinsAddress? {
            val m = REGEX.matchEntire(text) ?: return null
            val area = FinsArea.fromPrefix(m.groupValues[1]) ?: return null
            val word = m.groupValues[2].toIntOrNull() ?: return null
            val bitText = m.groupValues[3]
            val bit = if (bitText.isEmpty()) null else bitText.toInt()
            if (word > MAX_WORD || (bit != null && bit > 15)) return null
            return FinsAddress(area, word, bit)
        }
    }
}
