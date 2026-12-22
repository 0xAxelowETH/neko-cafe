package com.nekocafe.terminal.pkg

import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.zip.GZIPOutputStream

/**
 * Writes a folder as a .tar.gz archive (the home backup in Settings), in the format
 * [TarExtractor] reads: regular files, folders, symlinks (stored as links, never
 * followed) and GNU long names for paths longer than 100 bytes.
 */
class TarWriter(
    /** The target of [file] if it is a symlink, else null; injected for JVM tests. */
    private val readLink: (File) -> String? = ::androidReadLink,
) {

    /**
     * Archives everything inside [root] (not [root] itself) to [out], skipping paths for
     * which [skip] (given the root-relative path) is true. Returns the number of entries.
     */
    fun write(root: File, out: OutputStream, skip: (String) -> Boolean = { false }): Int {
        var count = 0
        val gz = GZIPOutputStream(out, 64 * 1024)
        fun visit(dir: File, prefix: String) {
            val children = dir.listFiles()?.sortedBy { it.name } ?: return
            for (f in children) {
                val name = prefix + f.name
                if (skip(name)) continue
                val link = readLink(f)
                when {
                    link != null -> { entry(gz, name, TYPE_SYMLINK, 0b111_111_111, 0, link); count++ }
                    f.isDirectory -> {
                        entry(gz, "$name/", TYPE_DIR, 0b111_000_000, 0, "")
                        count++
                        visit(f, "$name/")
                    }
                    f.isFile -> {
                        val mode = if (f.canExecute()) 0b111_000_000 else 0b110_000_000
                        val size = f.length()
                        entry(gz, name, TYPE_FILE, mode, size, "")
                        var written = 0L
                        f.inputStream().use { input ->
                            val buf = ByteArray(64 * 1024)
                            while (written < size) {
                                val n = input.read(buf, 0, minOf(buf.size.toLong(), size - written).toInt())
                                if (n < 0) break
                                gz.write(buf, 0, n)
                                written += n
                            }
                        }
                        // A file that shrank while it was read: pad it, the header promised [size].
                        while (written < size) { gz.write(0); written++ }
                        pad(gz, size)
                        count++
                    }
                    // sockets, fifos: nothing to back up
                }
            }
        }
        visit(root, "")
        gz.write(ByteArray(BLOCK * 2)) // end-of-archive marker
        gz.finish()
        gz.flush()
        return count
    }

    private fun entry(out: OutputStream, name: String, type: Char, mode: Int, size: Long, link: String) {
        val nameBytes = name.toByteArray(Charsets.UTF_8)
        if (nameBytes.size > 100) {
            // GNU long name: a "././@LongLink" entry whose data is the real name.
            header(out, "././@LongLink".toByteArray(), 'L', 0, nameBytes.size + 1L, ByteArray(0))
            out.write(nameBytes)
            out.write(0)
            pad(out, nameBytes.size + 1L)
        }
        val linkBytes = link.toByteArray(Charsets.UTF_8)
        if (linkBytes.size > 100) throw IOException("Link target too long for the archive: $name -> $link")
        header(out, nameBytes.copyOf(minOf(nameBytes.size, 100)), type, mode, size, linkBytes)
    }

    private fun header(out: OutputStream, name: ByteArray, type: Char, mode: Int, size: Long, link: ByteArray) {
        val h = ByteArray(BLOCK)
        System.arraycopy(name, 0, h, 0, minOf(name.size, 100))
        octal(h, 100, 8, mode.toLong())
        octal(h, 108, 8, 0) // uid
        octal(h, 116, 8, 0) // gid
        octal(h, 124, 12, size)
        octal(h, 136, 12, System.currentTimeMillis() / 1000)
        for (i in 148 until 156) h[i] = ' '.code.toByte() // checksum is computed with spaces here
        h[156] = type.code.toByte()
        System.arraycopy(link, 0, h, 157, link.size)
        "ustar\u000000".toByteArray().copyInto(h, 257)
        val sum = h.sumOf { it.toInt() and 0xFF }
        val chk = String.format("%06o", sum).toByteArray()
        chk.copyInto(h, 148)
        h[154] = 0
        h[155] = ' '.code.toByte()
        out.write(h)
    }

    private fun octal(h: ByteArray, offset: Int, length: Int, value: Long) {
        val s = java.lang.Long.toOctalString(value).padStart(length - 1, '0')
        if (s.length > length - 1) throw IOException("Value too large for the archive: $value")
        s.toByteArray().copyInto(h, offset)
        h[offset + length - 1] = 0
    }

    private fun pad(out: OutputStream, size: Long) {
        val rest = (BLOCK - (size % BLOCK).toInt()) % BLOCK
        if (rest > 0) out.write(ByteArray(rest))
    }

    companion object {
        private const val BLOCK = 512
        private const val TYPE_FILE = '0'
        private const val TYPE_SYMLINK = '2'
        private const val TYPE_DIR = '5'

        private fun androidReadLink(file: File): String? = try {
            val st = android.system.Os.lstat(file.path)
            if (android.system.OsConstants.S_ISLNK(st.st_mode)) android.system.Os.readlink(file.path) else null
        } catch (_: android.system.ErrnoException) {
            null
        }
    }
}
