/*
 * FINSDroid Link
 * Copyright (C) 2026 X. Rodriguez
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.xarosu.finsdroid.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ValueFormatTest {

    @Test
    fun formatWord() {
        assertEquals("65535", ValueFormat.UNSIGNED.format(0xFFFF))
        assertEquals("-1", ValueFormat.SIGNED.format(0xFFFF))
        assertEquals("0x007B", ValueFormat.HEX.format(123))
        assertEquals("0000 0000 0111 1011", ValueFormat.BINARY.format(123))
    }

    @Test
    fun parseWord() {
        assertEquals(123, ValueFormat.parseWord("123"))
        assertEquals(0xFFFB, ValueFormat.parseWord("-5"))
        assertEquals(0x1F, ValueFormat.parseWord("0x1F"))
        assertEquals(0x1F, ValueFormat.parseWord("#1f"))
        assertEquals(10, ValueFormat.parseWord("0b1010"))
        assertEquals(0xFFFF, ValueFormat.parseWord("65535"))
        assertNull(ValueFormat.parseWord("65536"))
        assertNull(ValueFormat.parseWord("-32769"))
        assertNull(ValueFormat.parseWord("abc"))
        assertNull(ValueFormat.parseWord(""))
    }

    @Test
    fun parseBit() {
        assertEquals(true, ValueFormat.parseBit("ON"))
        assertEquals(false, ValueFormat.parseBit("0"))
        assertNull(ValueFormat.parseBit("2"))
    }
}
