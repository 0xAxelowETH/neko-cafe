package com.nekocafe.terminal.view

import com.nekocafe.terminal.emulator.TerminalEmulator
import org.junit.Assert.assertEquals
import org.junit.Test

class TextSelectionTest {

    private fun screenWith(text: String) = TerminalEmulator(30, 4) {}.apply { appendText(text) }.screen

    @Test
    fun startOnTailSnapsToHead() {
        // "hi 😀 yo": 😀 occupies columns 3 (head) and 4 (tail)
        val screen = screenWith("hi 😀 yo")
        val sel = TextSelection()
        sel.set(0, 4, 0, 4)
        sel.snapToWideChars(screen)
        assertEquals(3, sel.startCol)
        assertEquals(4, sel.endCol)
        assertEquals("😀", sel.text(screen))
    }

    @Test
    fun endOnHeadSnapsToTail() {
        val screen = screenWith("hi 😀 yo")
        val sel = TextSelection()
        sel.set(0, 0, 0, 3)
        sel.snapToWideChars(screen)
        assertEquals(4, sel.endCol)
        assertEquals("hi 😀", sel.text(screen))
    }

    @Test
    fun longPressOnEmojiTailSelectsWholeCluster() {
        val family = "👨‍👩‍👧"
        val screen = screenWith("a $family b")
        val sel = TextSelection()
        sel.selectWord(screen, 0, 3) // tail cell of the family emoji
        sel.snapToWideChars(screen)
        assertEquals(family, sel.text(screen))
    }

    @Test
    fun wordWithEmojiIsSelectedTogether() {
        val screen = screenWith("say 你好👋 now")
        val sel = TextSelection()
        sel.selectWord(screen, 0, 5)
        assertEquals("你好👋", sel.text(screen))
    }

    @Test
    fun copiedTextKeepsSkinToneAndFlag() {
        val screen = screenWith("👍🏽 🇮🇩")
        val sel = TextSelection()
        sel.set(0, 0, 0, 4)
        sel.snapToWideChars(screen)
        assertEquals("👍🏽 🇮🇩", sel.text(screen))
    }

    @Test
    fun selectionFollowsTextWhenNewOutputScrolls() {
        val emu = TerminalEmulator(10, 3) {}
        emu.appendText("one\r\ntwo\r\nthree")
        val sel = TextSelection()
        sel.set(1, 0, 1, 2) // "two"
        val before = emu.screen.linesMovedUp
        emu.appendText("\r\nfour\r\nfive") // two lines move into history
        sel.shift(-(emu.screen.linesMovedUp - before).toInt(), -emu.screen.history.size)
        assertEquals("two", sel.text(emu.screen))
    }

    @Test
    fun selectionThatLeftTheHistoryIsCutOrCleared() {
        val sel = TextSelection()
        sel.set(-3, 4, -1, 2)
        sel.shift(-1, minRow = -3) // start row -4 no longer exists
        assertEquals(true, sel.active)
        assertEquals(-3, sel.startRow)
        assertEquals(0, sel.startCol)
        assertEquals(-2, sel.endRow)
        sel.shift(-5, minRow = -3)
        assertEquals(false, sel.active)
    }
}
