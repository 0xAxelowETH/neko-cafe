package com.nekocafe.terminal.emulator

import org.junit.Assert.assertEquals
import org.junit.Test

class EmulatorTest {

    private fun emulator(cols: Int = 20, rows: Int = 5) = TerminalEmulator(cols, rows) {}

    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    @Test
    fun codePointsAboveUnicodeRangeBecomeReplacementChars() {
        val emu = emulator()
        // F7 BF BF BF would decode to 0x1FFFFF, F4 90 80 80 to 0x110000: both invalid.
        emu.append(bytes(0xF7, 0xBF, 0xBF, 0xBF, 0xF4, 0x90, 0x80, 0x80))
        val line = emu.screen[0]
        assertEquals(0xFFFD, line.chars[0])
        assertEquals(0xFFFD, line.chars[1])
        assertEquals("\uFFFD\uFFFD", line.text()) // used to throw IllegalArgumentException
    }

    @Test
    fun surrogatesAndOverlongFormsBecomeReplacementChars() {
        val emu = emulator()
        emu.append(bytes(0xED, 0xA0, 0x80, 0xC0, 0xAF, 0xE0, 0x80, 0xAF))
        assertEquals("\uFFFD\uFFFD\uFFFD", emu.screen[0].text())
    }

    @Test
    fun invalidLeadBytesAndBrokenSequencesAreReplaced() {
        val emu = emulator()
        emu.append(bytes(0xFF, 'a'.code, 0xE2, 0x82, 'b'.code))
        assertEquals("\uFFFDa\uFFFDb", emu.screen[0].text())
    }

    @Test
    fun randomBytesNeverBreakTheScreen() {
        val emu = emulator(cols = 40, rows = 10)
        val random = java.util.Random(42)
        val data = ByteArray(200_000).also { random.nextBytes(it) }
        emu.append(data)
        for (i in -emu.screen.history.size until emu.rows) emu.screen.externalLine(i).text()
    }

    @Test
    fun validMultiByteTextStillWorks() {
        val emu = emulator()
        emu.appendText("é€😀")
        assertEquals("é€😀", emu.screen[0].text())
    }

    private fun styleAfter(sgr: String): Long {
        val emu = emulator()
        emu.appendText("\u001b[${sgr}mX")
        return emu.screen[0].styles[0]
    }

    @Test
    fun truecolorWithColonsWithAndWithoutColorSpace() {
        val red = TextStyle.TRUECOLOR_FLAG or 0xFF0000
        assertEquals(red, TextStyle.fg(styleAfter("38:2::255:0:0"))) // ITU form, empty color space
        assertEquals(red, TextStyle.fg(styleAfter("38:2:255:0:0"))) // common short form
        assertEquals(red, TextStyle.bg(styleAfter("48:2:0:255:0:0")))
        assertEquals(red, TextStyle.fg(styleAfter("38;2;255;0;0"))) // semicolon form still works
    }

    @Test
    fun indexedColorWithColons() {
        assertEquals(208, TextStyle.fg(styleAfter("38:5:208")))
        assertEquals(208, TextStyle.fg(styleAfter("38;5;208")))
    }

    @Test
    fun subParametersDoNotLeakIntoOtherCodes() {
        // "4:3" (curly underline) used to be read as underline + italic (3).
        val curly = styleAfter("4:3")
        assertEquals(TextStyle.UNDERLINE, TextStyle.attr(curly))
        assertEquals(0, TextStyle.attr(styleAfter("4:0")))
        // Underline color 58;2;R;G;B must not turn on DIM (2) or change the colors.
        val withUnderlineColor = styleAfter("1;58;2;10;20;30")
        assertEquals(TextStyle.BOLD, TextStyle.attr(withUnderlineColor))
        assertEquals(TextStyle.COLOR_FG, TextStyle.fg(withUnderlineColor))
        // Codes after sub-parameters are still applied.
        assertEquals(TextStyle.ITALIC, TextStyle.attr(styleAfter("38:5:1;3")))
    }

    @Test
    fun countsLinesThatMoveIntoHistory() {
        val emu = emulator(cols = 10, rows = 3)
        val screen = emu.screen
        emu.appendText("1\r\n2\r\n3")
        assertEquals(0L, screen.linesMovedUp)
        emu.appendText("\r\n4\r\n5")
        assertEquals(2L, screen.linesMovedUp)
        assertEquals("1", screen.externalLine(-2).text())
        // Growing the window pulls lines back from history.
        emu.resize(10, 4)
        assertEquals(1L, screen.linesMovedUp)
        assertEquals("1", screen.externalLine(-1).text())
    }

    @Test
    fun titleDropsControlAndDirectionCharactersAndIsShort() {
        val emu = emulator()
        emu.append("\u001b]0;safe\u202Etxt.exe\u0007".toByteArray())
        assertEquals("safetxt.exe", emu.title)
        emu.append(("\u001b]2;" + "x".repeat(500) + "\u001b\\").toByteArray())
        assertEquals(120, emu.title.length)
    }
}
