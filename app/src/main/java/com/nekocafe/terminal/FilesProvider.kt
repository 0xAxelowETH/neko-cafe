package com.nekocafe.terminal

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileNotFoundException

/**
 * Lets other apps read a file that `neko open` / `neko share` hands to them, read-only.
 *
 * The provider is not exported: another app can only open a URI it was given with a
 * read grant. Files can come from the app's own folders (home and $PREFIX) or, once storage
 * access is allowed, from shared storage. URIs look like
 * content://com.nekocafe.terminal.files/app/<path below files/> or .../shared/<path>.
 */
class FilesProvider : ContentProvider() {

    override fun onCreate() = true

    override fun getType(uri: Uri): String = mimeTypeOf(fileFor(uri).name)

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("files are shared read-only")
        val file = fileFor(uri)
        if (!file.isFile) throw FileNotFoundException(uri.toString())
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(
        uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?,
    ): Cursor {
        val file = fileFor(uri)
        val columns = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val row = columns.map {
            when (it) {
                OpenableColumns.DISPLAY_NAME -> file.name
                OpenableColumns.SIZE -> file.length()
                else -> null
            }
        }
        return MatrixCursor(columns, 1).apply { addRow(row) }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    private fun fileFor(uri: Uri): File {
        val segments = uri.pathSegments
        val root = roots(context!!)[segments.firstOrNull()] ?: throw FileNotFoundException(uri.toString())
        val file = File(root, segments.drop(1).joinToString(File.separator)).canonicalFile
        if (!file.path.startsWith(root.path + File.separator)) throw SecurityException("outside the shared folders")
        if (isPrivate(context!!, file)) throw SecurityException("this file is never shared")
        return file
    }

    companion object {
        const val AUTHORITY = "com.nekocafe.terminal.files"

        private fun roots(context: Context): Map<String, File> = mapOf(
            "app" to context.filesDir.canonicalFile,
            @Suppress("DEPRECATION")
            "shared" to Environment.getExternalStorageDirectory().canonicalFile,
        )

        /** A content:// URI for [file], or null if it is in none of the shared folders. */
        fun uriFor(context: Context, file: File): Uri? {
            val f = file.canonicalFile
            if (isPrivate(context, f)) return null
            for ((name, root) in roots(context)) {
                if (!f.path.startsWith(root.path + File.separator)) continue
                val builder = Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(name)
                f.path.substring(root.path.length + 1).split(File.separatorChar).forEach { builder.appendPath(it) }
                return builder.build()
            }
            return null
        }

        /** The encrypted agent keys stay inside the app, whatever is asked. */
        private fun isPrivate(context: Context, file: File): Boolean {
            val keys = File(context.filesDir, "agent-keys").canonicalPath
            return file.path == keys || file.path.startsWith(keys + File.separator)
        }

        fun mimeTypeOf(name: String): String {
            val ext = name.substringAfterLast('.', "").lowercase()
            return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                ?: when (ext) {
                    "md", "sh", "py", "js", "ts", "json", "kt", "c", "h", "txt", "log", "conf", "yml", "yaml" -> "text/plain"
                    else -> "application/octet-stream"
                }
        }
    }
}
