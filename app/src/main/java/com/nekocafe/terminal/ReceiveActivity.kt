package com.nekocafe.terminal

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Parcelable
import android.provider.OpenableColumns
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * "Share → Neko Cafe" from other apps: the shared files (or text) are saved in
 * ~/downloads, then the terminal opens. Nothing is run.
 */
class ReceiveActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val intent = intent
        val uris = streams(intent)
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        if (uris.isEmpty() && text.isNullOrEmpty()) {
            finish()
            return
        }
        val dir = File(filesDir, "home/downloads").apply { mkdirs() }
        if (uris.isNotEmpty()) Toast.makeText(this, "Saving to ~/downloads…", Toast.LENGTH_SHORT).show()
        val main = Handler(Looper.getMainLooper())
        thread(name = "NekoReceive") {
            val saved = ArrayList<String>()
            var failed = 0
            var budget = MAX_SHARE_BYTES
            for (uri in uris) {
                var target: File? = null
                try {
                    val file = uniqueFile(dir, safeName(displayName(uri) ?: "shared-file"))
                    target = file
                    contentResolver.openInputStream(uri)?.use { input ->
                        file.outputStream().use { budget -= copyLimited(input, it, budget, dir) }
                    } ?: throw java.io.IOException("unreadable")
                    saved += file.name
                } catch (_: Exception) {
                    target?.delete() // no half-written files
                    failed++
                }
            }
            if (uris.isEmpty() && text != null) {
                val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                val target = uniqueFile(dir, "shared-$stamp.txt")
                target.writeText(text + if (text.endsWith("\n")) "" else "\n")
                saved += target.name
            }
            main.post {
                val message = when {
                    saved.size == 1 -> "Saved to ~/downloads/${saved[0]}"
                    saved.isNotEmpty() -> "Saved ${saved.size} files to ~/downloads"
                    else -> "Could not save what was shared"
                } + if (failed > 0 && saved.isNotEmpty()) " ($failed could not be read)" else ""
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                finish()
            }
        }
    }

    private fun streams(intent: Intent): List<Uri> {
        val result = ArrayList<Uri>()
        when (intent.action) {
            Intent.ACTION_SEND -> parcelable(intent)?.let { result += it }
            Intent.ACTION_SEND_MULTIPLE -> result += parcelableList(intent)
        }
        // Only content:// links from other apps: a file:// path, or a link to one of this app's
        // own providers, could make this screen copy the app's private files on someone's behalf.
        return result.filter { it.scheme == "content" && !isOwnProvider(it) }
    }

    private fun isOwnProvider(uri: Uri): Boolean {
        val authority = uri.authority ?: return true
        if (authority.substringAfterLast('@').startsWith(packageName)) return true
        return try {
            packageManager.resolveContentProvider(authority.substringAfterLast('@'), 0)?.packageName == packageName
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Copies at most [budget] bytes and stops early if storage runs low, so a share (which any
     * app can start without asking) cannot fill the phone. Returns the bytes copied.
     */
    private fun copyLimited(input: java.io.InputStream, out: java.io.OutputStream, budget: Long, dir: File): Long {
        val buf = ByteArray(64 * 1024)
        var copied = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) return copied
            copied += n
            if (copied > budget) throw java.io.IOException("too large")
            if (copied % (8L * 1024 * 1024) < n && dir.usableSpace < MIN_FREE_BYTES) throw java.io.IOException("storage full")
            out.write(buf, 0, n)
        }
    }

    private fun parcelable(intent: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra<Parcelable>(Intent.EXTRA_STREAM) as? Uri
        }

    private fun parcelableList(intent: Intent): List<Uri> =
        if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra<Parcelable>(Intent.EXTRA_STREAM).orEmpty().mapNotNull { it as? Uri }
        }

    private fun displayName(uri: Uri): String? = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment
    } catch (_: Exception) {
        uri.lastPathSegment
    }

    companion object {
        /** At most this much is saved from one share, and never past [MIN_FREE_BYTES] free. */
        const val MAX_SHARE_BYTES = 4L * 1024 * 1024 * 1024
        const val MIN_FREE_BYTES = 256L * 1024 * 1024

        /** A plain file name: no folders, no hidden or special names, nothing unprintable. */
        fun safeName(raw: String): String {
            val name = raw.substringAfterLast('/').substringAfterLast('\\')
                .replace(Regex("[\\u0000-\\u001f\\u007f:*?\"<>|]"), "_")
                // Direction overrides can make "photo\u202Egnp.sh" look like "photohs.png".
                .replace(Regex("[\\u200e\\u200f\\u202a-\\u202e\\u2066-\\u2069]"), "")
                .trim().trimStart('.')
                .take(120)
            return name.ifEmpty { "shared-file" }
        }

        /** [name] in [dir], or "name (2).ext", "name (3).ext"… if it is taken. */
        fun uniqueFile(dir: File, name: String): File {
            var f = File(dir, name)
            if (!f.exists()) return f
            val base = name.substringBeforeLast('.', name)
            val ext = if ('.' in name) "." + name.substringAfterLast('.') else ""
            var i = 2
            while (f.exists()) f = File(dir, "$base ($i)$ext").also { i++ }
            return f
        }
    }
}
