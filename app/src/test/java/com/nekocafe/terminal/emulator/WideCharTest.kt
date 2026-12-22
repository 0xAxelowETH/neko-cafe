package com.nekocafe.terminal.emulator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WideCharTest {

    private fun emulator(cols: Int = 20, rows: Int = 5) = TerminalEmulator(cols, rows) {}

    private fun TerminalEmulator.row(r: Int) = screen[r]

    @Test
    fun widths() {
        assertEquals(1, WcWidth.of('a'.code))
        assertEquals(2, WcWidth.of(0x1F600)) // 😀
        assertEquals(2, WcWidth.of(0x65E5)) // 日
        assertEquals(0, WcWidth.of(0x200D)) // ZWJ
        assertEquals(0, WcWidth.of(0x1F3FD)) // skin tone
        assertEquals(0, WcWidth.of(0xFE0F)) // variation selector
        assertEquals(1, WcWidth.of(0x1F1EE)) // regional indicator (pairs into a flag)
    }

    @Test
    fun emojiTakesTwoCells() {
        val emu = emulator()
        emu.appendText("a😀b")
        val line = emu.row(0)
        assertEquals('a'.code, line.chars[0])
        assertEquals(0x1F600, line.chars[1])
        assertEquals(TerminalLine.WIDE_TAIL, line.chars[2])
        assertTrue(line.isWideHead(1))
        assertEquals('b'.code, line.chars[3])
        assertEquals(4, emu.cursorCol)
        assertEquals("a😀b", line.text())
    }

    @Test
    fun cjkTakesTwoCellsEach() {
        val emu = emulator()
        emu.appendText("日本")
        assertEquals(4, emu.cursorCol)
        assertEquals("日本", emu.row(0).text())
    }

    @Test
    fun zwjSequenceIsOneCluster() {
        val family = "👨‍👩‍👧"
        val emu = emulator()
        emu.appendText(family + "x")
        val line = emu.row(0)
        assertEquals(0x1F468, line.chars[0])
        assertEquals(TerminalLine.WIDE_TAIL, line.chars[1])
        assertEquals('x'.code, line.chars[2])
        assertEquals(3, emu.cursorCol)
        assertEquals(family + "x", line.text())
    }

    @Test
    fun skinToneStaysWithEmoji() {
        val emu = emulator()
        emu.appendText("👍🏽!")
        assertEquals(3, emu.cursorCol)
        assertEquals("👍🏽!", emu.row(0).text())
    }

    @Test
    fun flagPairIsOneWideCell() {
        val emu = emulator()
        emu.appendText("🇮🇩.")
        val line = emu.row(0)
        assertEquals(0x1F1EE, line.chars[0])
        assertEquals(TerminalLine.WIDE_TAIL, line.chars[1])
        assertEquals('.'.code, line.chars[2])
        assertEquals("🇮🇩.", line.text())
    }

    @Test
    fun wideCharWrapsWhenOnlyOneColumnLeft() {
        val emu = emulator(cols = 5)
        emu.appendText("abcd😀")
        assertEquals("abcd", emu.row(0).text())
        assertTrue(emu.row(0).wrapped)
        assertEquals(0x1F600, emu.row(1).chars[0])
        assertEquals(TerminalLine.WIDE_TAIL, emu.row(1).chars[1])
    }

    @Test
    fun overwritingHalfAWideCharClearsTheOtherHalf() {
        val emu = emulator()
        emu.appendText("😀\rx")
        val line = emu.row(0)
        assertEquals('x'.code, line.chars[0])
        assertEquals(' '.code, line.chars[1])
        assertFalse(line.isWideHead(0))
    }

    @Test
    fun deletingTheHeadRemovesTheTail() {
        val emu = emulator()
        emu.appendText("😀ab\r\u001b[P") // DCH 1 at column 0
        assertEquals(" ab", emu.row(0).text())
    }

    @Test
    fun cursorMovementBreaksClusters() {
        val emu = emulator()
        // ZWJ then a cursor move: the next emoji must NOT join the first one.
        emu.appendText("😀\u200D\u001b[C😀")
        val line = emu.row(0)
        assertEquals(0x1F600, line.chars[0])
        assertEquals(0x1F600, line.chars[3])
    }
}
