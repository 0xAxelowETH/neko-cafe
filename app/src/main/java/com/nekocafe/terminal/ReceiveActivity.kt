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
        val main = Handler(Looper.getMainLooper())
        thread(name = "NekoReceive") {
            val saved = ArrayList<String>()
            var failed = 0
            for (uri in uris) {
                try {
                    val target = uniqueFile(dir, safeName(displayName(uri) ?: "shared-file"))
                    contentResolver.openInputStream(uri)?.use { input ->
                        target.outputStream().use { input.copyTo(it) }
                    } ?: throw java.io.IOException("unreadable")
                    saved += target.name
                } catch (_: Exception) {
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
        // Only content:// links: a file:// path could point into this app's own private files.
        return result.filter { it.scheme == "content" }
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
        /** A plain file name: no folders, no hidden or special names, nothing unprintable. */
        fun safeName(raw: String): String {
            val name = raw.substringAfterLast('/').substringAfterLast('\\')
                .replace(Regex("[\\u0000-\\u001f\\u007f:*?\"<>|]"), "_")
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
