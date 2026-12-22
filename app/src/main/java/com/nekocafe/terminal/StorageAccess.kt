package com.nekocafe.terminal

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Environment
import android.system.Os
import java.io.File

/**
 * Shared storage for the shell: after the user allows it, ~/storage holds links to the
 * phone's shared folders (Download, DCIM, Pictures, ...), so `cp ~/storage/downloads/x .` works.
 */
object StorageAccess {

    fun isAllowed(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    /** (Re)creates the links in ~/storage. Returns the folder. */
    @Suppress("DEPRECATION")
    fun createLinks(context: Context): File {
        val dir = File(File(context.filesDir, "home"), "storage").apply { mkdirs() }
        val shared = Environment.getExternalStorageDirectory()
        val links = linkedMapOf(
            "shared" to shared,
            "downloads" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "dcim" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
            "pictures" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
            "music" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
            "movies" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
            "documents" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
        )
        for ((name, target) in links) {
            val link = File(dir, name)
            // Only replace links (or nothing): never delete a real folder the user made here.
            if (isLink(link)) link.delete()
            if (link.exists()) continue
            try {
                Os.symlink(target.absolutePath, link.absolutePath)
            } catch (_: Exception) {
                // A missing link is shown by `ls ~/storage`; the others still work.
            }
        }
        return dir
    }

    private fun isLink(f: File): Boolean = try {
        android.system.OsConstants.S_ISLNK(Os.lstat(f.absolutePath).st_mode)
    } catch (_: Exception) {
        false
    }
}
