package com.nekocafe.terminal.pkg

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * Extracts a .tar.gz package archive into a root directory.
 *
 * Supports regular files, directories, symlinks, hard links (installed as copies,
 * because Android may refuse to let apps create real hard links) and GNU long names. Entries that would
 * land outside the root (absolute paths, "..", or writing through a symlink that points
 * elsewhere) are rejected, so a package can only ever write inside $PREFIX.
 */
class TarExtractor(
    private val root: File,
    /** Creates a symlink; injected because android.system.Os is not available in JVM tests. */
    private val symlink: (target: String, link: File) -> Unit = ::androidSymlink,
) {

    class UnsafeEntryException(message: String) : IOException(message)

    /** Returns the root-relative paths of every file and symlink that was written. */
    fun extract(gzipped: InputStream): List<String> {
        val written = ArrayList<String>()
        val rootCanonical = root.canonicalFile
        val input = GZIPInputStream(gzipped)
        val header = ByteArray(BLOCK)
        var longName: String? = null

        while (true) {
            if (!readFully(input, header)) break
            if (header.all { it.toInt() == 0 }) break // end-of-archive marker

            val rawName = longName ?: (field(header, 345, 155).let { if (it.isEmpty()) "" else "$it/" } + field(header, 0, 100))
            longName = null
            val type = header[156].toInt().toChar()
            val size = octal(header, 124, 12)
            val mode = octal(header, 100, 8).toInt()

            when (type) {
                'L' -> { // GNU long name: the data block holds the real name of the next entry
                    if (size > MAX_LONG_NAME) throw UnsafeEntryException("Refusing a file name of $size bytes")
                    longName = String(readData(input, size), Charsets.UTF_8).trimEnd('\u0000')
                    continue
                }
                'x', 'g' -> { // PAX headers: not needed for our packages
                    skipData(input, size)
                    continue
                }
            }

            val name = normalize(rawName)
            if (name == null) { // the archive root itself ("./")
                skipData(input, size)
                continue
            }
            val target = File(rootCanonical, name)
            checkInside(rootCanonical, target.parentFile!!, name)

            when (type) {
                '5' -> {
                    target.mkdirs()
                    skipData(input, size)
                }
                '2' -> {
                    val linkTarget = field(header, 157, 100)
                    target.parentFile?.mkdirs()
                    if (target.exists() || isSymlink(target)) target.delete()
                    symlink(linkTarget, target)
                    written.add(name)
                    skipData(input, size)
                }
                '0', '\u0000', '7' -> {
                    target.parentFile?.mkdirs()
                    checkInside(rootCanonical, target.parentFile!!.canonicalFile, name)
                    val executable = (mode and 0b001_001_001) != 0 ||
                        name.startsWith("bin/") || name.startsWith("libexec/")
                    writeReplacing(target, name, executable) { out -> copyData(input, out, size) }
                    written.add(name)
                }
                '1' -> { // hard link to a file earlier in the same archive: installed as a copy
                    val sourceName = normalize(field(header, 157, 100))
                        ?: throw UnsafeEntryException("Hard link '$name' has no target")
                    val source = File(rootCanonical, sourceName)
                    checkInside(rootCanonical, source.parentFile!!, sourceName)
                    if (sourceName !in written || !source.isFile) {
                        throw IOException("Hard link '$name' points to '$sourceName', which is not in the archive")
                    }
                    target.parentFile?.mkdirs()
                    checkInside(rootCanonical, target.parentFile!!.canonicalFile, name)
                    writeReplacing(target, name, source.canExecute()) { out ->
                        source.inputStream().use { it.copyTo(out) }
                    }
                    written.add(name)
                    skipData(input, size)
                }
                else -> skipData(input, size) // devices, fifos: not needed in packages
            }
        }
        return written
    }

    /**
     * Writes a new file next to [target], then renames it over [target]. Overwriting in place
     * would fail with "Text file busy" when [target] is a program that is running (upgrading
     * bash from inside bash) and would leave a half-written file if the download is cut short.
     * A rename swaps the file atomically; running programs keep using the old copy. If
     * [target] is a symlink, the link itself is replaced, never the file it points to.
     */
    private fun writeReplacing(target: File, name: String, executable: Boolean, write: (java.io.OutputStream) -> Unit) {
        val tmp = File(target.parentFile, ".${target.name}.neko-new")
        try {
            tmp.outputStream().use(write)
            // Owner-only is enough: everything under $PREFIX is used by this app's user only.
            if (executable) tmp.setExecutable(true, true)
            if (!tmp.renameTo(target)) {
                // Some file systems (e.g. Windows, in unit tests) refuse to rename over a file.
                target.delete()
                if (!tmp.renameTo(target)) throw IOException("Cannot write '$name'")
            }
        } finally {
            tmp.delete() // no-op after a successful rename
        }
    }

    private fun checkInside(root: File, dir: File, name: String) {
        val canonical = dir.canonicalFile
        if (canonical != root && !canonical.path.startsWith(root.path + File.separator)) {
            throw UnsafeEntryException("Refusing to extract '$name' outside the install directory")
        }
    }

    /** Strips "./", rejects absolute paths and "..". Returns null for the archive root. */
    private fun normalize(raw: String): String? {
        var name = raw.replace('\\', '/')
        while (name.startsWith("./")) name = name.substring(2)
        name = name.trimEnd('/')
        if (name.isEmpty() || name == ".") return null
        if (name.startsWith("/")) throw UnsafeEntryException("Refusing absolute path '$raw'")
        if (name.split('/').any { it == ".." }) throw UnsafeEntryException("Refusing path with '..': '$raw'")
        return name
    }

    private fun readData(input: InputStream, size: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        copyData(input, out, size)
        return out.toByteArray()
    }

    private fun copyData(input: InputStream, out: java.io.OutputStream, size: Long) {
        val buf = ByteArray(8192)
        var remaining = size
        while (remaining > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
            if (n < 0) throw IOException("Truncated archive")
            out.write(buf, 0, n)
            remaining -= n
        }
        skipPadding(input, size)
    }

    private fun skipData(input: InputStream, size: Long) {
        var remaining = size
        val buf = ByteArray(8192)
        while (remaining > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
            if (n < 0) throw IOException("Truncated archive")
            remaining -= n
        }
        skipPadding(input, size)
    }

    private fun skipPadding(input: InputStream, size: Long) {
        val pad = ((BLOCK - (size % BLOCK)) % BLOCK).toInt()
        if (pad > 0) readFully(input, ByteArray(pad))
    }

    private fun readFully(input: InputStream, buf: ByteArray): Boolean {
        var off = 0
        while (off < buf.size) {
            val n = input.read(buf, off, buf.size - off)
            if (n < 0) {
                if (off == 0) return false
                throw IOException("Truncated archive")
            }
            off += n
        }
        return true
    }

    private fun field(h: ByteArray, offset: Int, length: Int): String {
        var end = offset
        while (end < offset + length && h[end].toInt() != 0) end++
        return String(h, offset, end - offset, Charsets.UTF_8)
    }

    private fun octal(h: ByteArray, offset: Int, length: Int): Long {
        val s = field(h, offset, length).trim()
        return if (s.isEmpty()) 0 else s.toLong(8)
    }

    private fun isSymlink(f: File): Boolean = try {
        f.canonicalFile != f.absoluteFile.parentFile!!.canonicalFile.resolve(f.name)
    } catch (_: IOException) {
        false
    }

    companion object {
        private const val BLOCK = 512
        private const val MAX_LONG_NAME = 64L * 1024

        private fun androidSymlink(target: String, link: File) {
            android.system.Os.symlink(target, link.path)
        }
    }
}
