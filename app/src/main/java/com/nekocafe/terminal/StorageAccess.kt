package com.nekocafe.terminal

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.system.Os
import java.io.File

/**
 * Shared storage for the shell: after the user allows it, ~/storage holds links to the
 * phone's shared folders (Download, DCIM, Pictures, ...), so `cp ~/storage/downloads/x .` works.
 */
object StorageAccess {

    /**
     * Up to Android 10 the storage permission is enough. From Android 11 on, an app that
     * targets an older Android only sees its own media with it, so the "All files access"
     * setting is needed to use shared folders like a computer's.
     */
    fun isAllowed(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }

    /** true if access is asked for on a settings screen rather than in a permission dialog. */
    val usesSettingsScreen: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    /** The settings screen where the user turns on "All files access" for Neko Cafe. */
    // @RequiresApi would need a support library; callers check usesSettingsScreen / SDK_INT.
    @android.annotation.SuppressLint("UseRequiresApi")
    @android.annotation.TargetApi(Build.VERSION_CODES.R)
    fun settingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))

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
