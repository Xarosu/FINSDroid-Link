/*
 * FINSDroid Link
 * Copyright (C) 2026 X. Rodriguez
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.xarosu.finsdroid.ui

/** Cómo se muestra una palabra de 16 bits. */
enum class ValueFormat {
    UNSIGNED, SIGNED, HEX, BINARY;

    fun format(word: Int): String = when (this) {
        UNSIGNED -> (word and 0xFFFF).toString()
        SIGNED -> (word and 0xFFFF).toShort().toString()
        HEX -> "0x%04X".format(word and 0xFFFF)
        BINARY -> (word and 0xFFFF).toString(2).padStart(16, '0').chunked(4).joinToString(" ")
    }

    companion object {
        /**
         * Interpreta un valor escrito por el usuario: decimal (con o sin signo),
         * hexadecimal (`0x1F`, `#1F`) o binario (`0b1010`). Devuelve 16 bits o null.
         */
        fun parseWord(text: String): Int? {
            val t = text.trim().replace("_", "").replace(" ", "").lowercase()
            val v: Int = when {
                t.startsWith("0x") -> t.substring(2).toIntOrNull(16)
                t.startsWith("#") -> t.substring(1).toIntOrNull(16)
                t.startsWith("0b") -> t.substring(2).toIntOrNull(2)
                else -> t.toIntOrNull()
            } ?: return null
            return if (v in -32768..65535) v and 0xFFFF else null
        }

        /** Valor de bit: 1/0, on/off, true/false. */
        fun parseBit(text: String): Boolean? = when (text.trim().lowercase()) {
            "1", "on", "true", "si", "sí", "yes" -> true
            "0", "off", "false", "no" -> false
            else -> null
        }
    }
}
