package com.nekocafe.terminal.pkg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

class TarWriterTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun backupRestoresWithTheExtractor() {
        val home = tmp.newFolder("home")
        File(home, "notes.txt").writeText("hello 🐱\n")
        File(home, "projects/app/src").mkdirs()
        File(home, "projects/app/src/main.py").writeText("print('hi')\n")
        File(home, "empty-dir").mkdirs()
        val longName = "deep/" + "a".repeat(90) + "/" + "b".repeat(40) + ".txt"
        File(home, longName).apply { parentFile!!.mkdirs(); writeText("long") }
        val big = ByteArray(70_000) { (it % 251).toByte() }
        File(home, "big.bin").writeBytes(big)
        // Stands in for a symlink (JVM tests cannot make real ones on every system).
        File(home, "storage").writeText("placeholder")
        File(home, "skip-me").writeText("secret")

        val out = ByteArrayOutputStream()
        val readLink: (File) -> String? = { f -> if (f.name == "storage") "/sdcard" else null }
        val count = TarWriter(readLink).write(home, out) { it == "skip-me" }
        assertTrue(count >= 8)

        val restored = tmp.newFolder("restored")
        val links = HashMap<String, String>()
        val written = TarExtractor(restored) { target, link -> links[link.relativeTo(restored.canonicalFile).path.replace('\\', '/')] = target }
            .extract(ByteArrayInputStream(out.toByteArray()))

        assertEquals("hello 🐱\n", File(restored, "notes.txt").readText())
        assertEquals("print('hi')\n", File(restored, "projects/app/src/main.py").readText())
        assertTrue(File(restored, "empty-dir").isDirectory)
        assertEquals("long", File(restored, longName).readText())
        assertTrue(big.contentEquals(File(restored, "big.bin").readBytes()))
        assertEquals(mapOf("storage" to "/sdcard"), links)
        assertFalse(File(restored, "skip-me").exists())
        assertTrue("notes.txt" in written)
    }

    @Test
    fun emptyFolderMakesAValidArchive() {
        val out = ByteArrayOutputStream()
        assertEquals(0, TarWriter { null }.write(tmp.newFolder("empty"), out))
        val written = TarExtractor(tmp.newFolder("to")) { _, _ -> }.extract(ByteArrayInputStream(out.toByteArray()))
        assertTrue(written.isEmpty())
    }
}
