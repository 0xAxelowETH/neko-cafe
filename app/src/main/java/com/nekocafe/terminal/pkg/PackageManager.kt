package com.nekocafe.terminal.pkg

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** A user-facing failure; its message is printed as-is. */
class NekoException(message: String) : Exception(message)

/** Downloads a URL into a file, reporting (bytesDone, bytesTotal or -1). */
fun interface Fetcher {
    fun download(url: String, dest: File, progress: (Long, Long) -> Unit)
}

/** A download that must not be tried again (too large, or refused by the server). */
open class FinalDownloadException(message: String) : IOException(message)

/**
 * Fetches http(s):// and file:// URLs. Phone networks drop out now and then (no DNS for a
 * moment, a reset connection), so a failed download is tried [ATTEMPTS] times before giving up;
 * a refusal from the server or a download over its size limit is not retried.
 */
object UrlFetcher : Fetcher {
    const val ATTEMPTS = 3
    /** Pause before attempt 2, 3, ...; tests set it to zero. */
    @Volatile var retryDelaysMs = longArrayOf(2_000, 5_000)

    override fun download(url: String, dest: File, progress: (Long, Long) -> Unit) {
        var attempt = 1
        while (true) {
            try {
                downloadOnce(url, dest, progress)
                return
            } catch (e: FinalDownloadException) {
                throw e
            } catch (e: java.io.FileNotFoundException) {
                throw e // not there: trying again will not help
            } catch (e: IOException) {
                if (attempt >= ATTEMPTS) throw e
                Thread.sleep(retryDelaysMs.getOrElse(attempt - 1) { retryDelaysMs.lastOrNull() ?: 0 })
                attempt++
            }
        }
    }

    private fun downloadOnce(url: String, dest: File, progress: (Long, Long) -> Unit) {
        val conn = URL(url).openConnection()
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.setRequestProperty("User-Agent", "neko-cafe")
        if (conn is HttpURLConnection) {
            conn.instanceFollowRedirects = true
            val code = conn.responseCode
            if (code !in 200..299) {
                val message = "HTTP $code for $url"
                // Server errors (5xx) and rate limits may pass; anything else will not.
                if (code in 500..599 || code == 429 || code == 408) throw IOException(message)
                throw FinalDownloadException(message)
            }
        }
        val total = conn.contentLengthLong
        conn.getInputStream().use { input ->
            dest.outputStream().use { out ->
                val buf = ByteArray(32 * 1024)
                var done = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    progress(done, total)
                }
            }
        }
    }
}

/**
 * The Neko Cafe package manager. Packages are .tar.gz archives extracted into $PREFIX.
 *
 * State lives in $PREFIX/var/lib/neko:
 *   index.json          cached menu from the source
 *   installed/<name>    first line: version, then one installed path per line
 *   cache/              downloads in progress
 * The source URL is read from $PREFIX/etc/neko/sources.
 */
class PackageManager(
    val prefix: File,
    val arch: String,
    private val fetcher: Fetcher = UrlFetcher,
    private val extractor: TarExtractor = TarExtractor(prefix),
    private val out: Output = Output.SILENT,
    /** Sources whose menu must be signed: source URL -> public key (see [MenuSignature]). */
    private val signingKeys: Map<String, String> = mapOf(OFFICIAL_SOURCE to OFFICIAL_KEY),
) {
    interface Output {
        fun step(message: String)
        fun progress(done: Long, total: Long)
        fun done(message: String)

        companion object {
            val SILENT = object : Output {
                override fun step(message: String) {}
                override fun progress(done: Long, total: Long) {}
                override fun done(message: String) {}
            }
        }
    }

    private val stateDir = File(prefix, "var/lib/neko")
    private val installedDir = File(stateDir, "installed")
    private val cacheDir = File(stateDir, "cache")
    private val indexFile = File(stateDir, "index.json")
    private val sourcesFile = File(prefix, "etc/neko/sources")

    // ------------------------------------------------------------------
    // Source
    // ------------------------------------------------------------------

    /** The menu source: a base URL whose index.json lists the packages, or null if unset. */
    fun source(): String? {
        if (!sourcesFile.exists()) return null
        return sourcesFile.readLines().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
    }

    fun setSource(url: String) {
        val clean = url.trim().trimEnd('/')
        if (!(clean.startsWith("https://") || clean.startsWith("http://") || clean.startsWith("file:/"))) {
            throw NekoException("The source must be an https://, http:// or file:// URL")
        }
        sourcesFile.parentFile?.mkdirs()
        sourcesFile.writeText("# Neko Cafe package source (base URL that contains index.json)\n$clean\n")
        indexFile.delete() // the old menu belongs to the old source
    }

    /**
     * true for a plain http:// source: the menu, and with it the checksums, could be altered
     * on the way, so the checksum check no longer protects the downloads.
     */
    fun isInsecureSource(): Boolean = source()?.startsWith("http://", ignoreCase = true) == true

    private fun indexUrl(): String {
        val src = source() ?: throw NekoException(
            "No menu source is set yet.\nSet one with: neko source <url>"
        )
        return if (src.endsWith(".json")) src else "$src/index.json"
    }

    // ------------------------------------------------------------------
    // Menu
    // ------------------------------------------------------------------

    /** true if the menu of the current source must carry a valid signature. */
    fun isSignedSource(): Boolean = source()?.let { signingKeys[it.trimEnd('/')] } != null

    /** Downloads the latest menu from the source (and checks its signature, if it needs one). */
    fun refresh(): PackageIndex {
        val url = indexUrl()
        stateDir.mkdirs()
        val tmp = File(stateDir, "index.json.part")
        val sigTmp = File(stateDir, "index.json.sig.part")
        try {
            fetcher.download(url, tmp, limited(MAX_MENU_BYTES, "The menu"))
            val key = source()?.let { signingKeys[it.trimEnd('/')] }
            if (key != null) {
                try {
                    fetcher.download("$url.sig", sigTmp, limited(MAX_SIGNATURE_BYTES, "The menu's signature"))
                } catch (e: IOException) {
                    throw NekoException("Could not fetch the menu's signature from $url.sig\n(${e.message})")
                }
                if (!MenuSignature.verify(key, tmp.readBytes(), sigTmp.readBytes())) {
                    throw NekoException(
                        "The menu's signature is not valid, so it was not used.\n" +
                            "It may have been tampered with on the way. Please try again later."
                    )
                }
            }
            val index = try {
                PackageIndex.parse(tmp.readText())
            } catch (e: Exception) {
                throw NekoException("The menu at $url is not valid: ${e.message}")
            }
            // A signed menu cannot be altered, but an old one could be served again in place of
            // the current one, to keep you on versions with known problems. Refuse to go back.
            if (key != null) {
                val previous = try {
                    if (indexFile.exists()) PackageIndex.parse(indexFile.readText()).generated else 0
                } catch (_: Exception) {
                    0
                }
                if (index.generated < previous) {
                    throw NekoException(
                        "The menu from $url is older than the one you already have, so it was not used.\n" +
                            "Someone may be serving an old copy. Please try again later."
                    )
                }
            }
            if (!tmp.renameTo(indexFile)) {
                indexFile.delete()
                tmp.renameTo(indexFile)
            }
            return index
        } catch (e: IOException) {
            throw NekoException("Could not fetch the menu from $url\n(${e.message})")
        } finally {
            tmp.delete()
            sigTmp.delete()
        }
    }

    /** The cached menu, downloading it first if there is none yet. */
    fun index(): PackageIndex =
        if (indexFile.exists()) PackageIndex.parse(indexFile.readText()) else refresh()

    fun search(term: String?): List<PackageInfo> {
        val all = index().packages.values
        if (term.isNullOrBlank()) return all.sortedBy { it.name }
        val t = term.lowercase()
        return all.filter { t in it.name.lowercase() || t in it.description.lowercase() }.sortedBy { it.name }
    }

    // ------------------------------------------------------------------
    // Installed packages
    // ------------------------------------------------------------------

    /** name -> installed version */
    fun installed(): Map<String, String> {
        val files = installedDir.listFiles() ?: return emptyMap()
        return files.filter { it.isFile }
            .associate { it.name to (it.useLines { lines -> lines.firstOrNull() } ?: "?") }
            .toSortedMap()
    }

    /** Files of an installed package, relative to the prefix; empty if it is not installed. */
    fun filesOf(name: String): List<String> = installedFiles(name)

    /** Deletes leftover downloads (from interrupted orders); returns the bytes freed. */
    fun clean(): Long {
        val leftovers = cacheDir.listFiles() ?: return 0
        var freed = 0L
        for (f in leftovers) {
            val size = f.length()
            if (f.isFile && f.delete()) freed += size
        }
        return freed
    }

    private fun installedFiles(name: String): List<String> {
        if (!PackageInfo.isValidName(name)) return emptyList()
        val f = File(installedDir, name)
        if (!f.exists()) return emptyList()
        return f.readLines().drop(1).filter { it.isNotBlank() }
    }

    // ------------------------------------------------------------------
    // Ordering (install)
    // ------------------------------------------------------------------

    /**
     * Installs [names] and their dependencies, dependencies first.
     * Packages already installed at the menu's version are skipped unless [reinstall].
     * Returns the packages that were actually installed.
     */
    fun order(names: List<String>, reinstall: Boolean = false): List<PackageInfo> {
        val index = index()
        val plan = resolve(index, names)
        val current = installed()
        val todo = plan.filter { pkg ->
            reinstall && pkg.name in names || current[pkg.name] != pkg.version
        }
        for (pkg in todo) installOne(index, pkg)
        return todo
    }

    /** Dependency order: every package comes after the packages it depends on. */
    fun resolve(index: PackageIndex, names: List<String>): List<PackageInfo> {
        val result = LinkedHashMap<String, PackageInfo>()
        val visiting = HashSet<String>()

        fun visit(name: String, requiredBy: String?) {
            if (name in result) return
            val pkg = index[name] ?: throw NekoException(
                if (requiredBy == null) "'$name' is not on the menu. Try: neko menu"
                else "'$name' (needed by $requiredBy) is not on the menu"
            )
            if (!visiting.add(name)) throw NekoException("Circular dependency involving '$name'")
            if (pkg.fileFor(arch) == null) {
                throw NekoException("'$name' is not available for this device ($arch)")
            }
            for (dep in pkg.depends) visit(dep, name)
            visiting.remove(name)
            result[name] = pkg
        }

        for (n in names) visit(n, null)
        return result.values.toList()
    }

    private fun installOne(index: PackageIndex, pkg: PackageInfo) {
        val file = pkg.fileFor(arch)!!
        val url = URL(URL(indexUrl()), file.url).toString()
        cacheDir.mkdirs()
        val archive = File(cacheDir, "${pkg.name}-${pkg.version}.tar.gz")
        try {
            out.step("Brewing ${pkg.name} ${pkg.version}")
            try {
                // The menu gives the exact size; a download that grows past it is not the package.
                val stopAtSize = limited(file.size, "The download of ${pkg.name}")
                fetcher.download(url, archive) { done, total ->
                    stopAtSize(done, total)
                    out.progress(done, if (total > 0) total else file.size)
                }
            } catch (e: IOException) {
                throw NekoException("Download of ${pkg.name} failed: ${e.message}")
            }

            val actual = sha256(archive)
            if (!actual.equals(file.sha256, ignoreCase = true)) {
                throw NekoException(
                    "Checksum mismatch for ${pkg.name}: the download is corrupted or was tampered with.\n" +
                        "expected ${file.sha256}\n     got $actual"
                )
            }

            // Upgrading: remove files of the old version that the new one no longer ships.
            val oldFiles = installedFiles(pkg.name).toSet()
            val newFiles = try {
                archive.inputStream().use { extractor.extract(it) }
            } catch (e: TarExtractor.UnsafeEntryException) {
                throw NekoException("${pkg.name} contains an unsafe file and was not installed: ${e.message}")
            }
            for (stale in oldFiles - newFiles.toSet()) deletePath(stale)

            installedDir.mkdirs()
            File(installedDir, pkg.name).writeText(
                (listOf(pkg.version) + newFiles).joinToString("\n", postfix = "\n")
            )
            out.done("Served: ${pkg.name} ${pkg.version}")
        } finally {
            archive.delete()
        }
    }

    // ------------------------------------------------------------------
    // Removing
    // ------------------------------------------------------------------

    /** Names of installed packages that depend on [name] (according to the cached menu). */
    fun dependents(name: String): List<String> {
        val idx = if (indexFile.exists()) index() else return emptyList()
        return installed().keys.filter { it != name && idx[it]?.depends?.contains(name) == true }
    }

    fun remove(name: String, force: Boolean = false) {
        if (!PackageInfo.isValidName(name) || !File(installedDir, name).isFile) {
            throw NekoException("'$name' is not installed")
        }
        val users = dependents(name)
        if (users.isNotEmpty() && !force) {
            throw NekoException(
                "'$name' is needed by: ${users.joinToString(", ")}\n" +
                    "Remove those first, or use: neko remove --force $name"
            )
        }
        for (path in installedFiles(name)) deletePath(path)
        File(installedDir, name).delete()
    }

    private fun deletePath(relative: String) {
        // The lists are written by the extractor, which only records safe paths; check anyway
        // so an edited or damaged list can never delete anything outside $PREFIX.
        if (relative.startsWith("/") || relative.split('/').any { it == ".." || it.isEmpty() }) return
        val f = File(prefix, relative)
        f.delete()
        // Clean up directories that became empty, but never $PREFIX itself.
        var dir = f.parentFile
        val root = prefix.absoluteFile
        while (dir != null && dir.absoluteFile != root && dir.isDirectory && (dir.list()?.isEmpty() == true)) {
            dir.delete()
            dir = dir.parentFile
        }
    }

    /** Installed packages whose menu version differs from the installed one. */
    fun upgradable(): List<PackageInfo> {
        val idx = index()
        return installed().mapNotNull { (name, version) -> idx[name]?.takeIf { it.version != version } }
    }

    companion object {
        /** The official menu, published by .github/workflows/packages.yml. */
        /** Largest menu and signature accepted, so a bad source cannot fill memory or storage. */
        const val MAX_MENU_BYTES = 16L * 1024 * 1024
        const val MAX_SIGNATURE_BYTES = 4L * 1024

        /** A download progress callback that stops the download once it passes [max] bytes. */
        fun limited(max: Long, what: String): (Long, Long) -> Unit = { done, _ ->
            if (max > 0 && done > max) throw FinalDownloadException("$what is larger than expected ($max bytes); stopped")
        }

        const val OFFICIAL_SOURCE = "https://0xaxeloweth.github.io/neko-cafe"

        /**
         * Public key of the official menu (tools/neko-repo/menu-signing.pub.pem); the private
         * key signs it in the menu build. A unit test checks that the two match.
         */
        const val OFFICIAL_KEY =
            "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEm7PyyMvmLl4yptOAJSSQVZuYFoB/" +
                "DAKiX37cXtxP7Eu5tqFlbkqEl09VqLeBwDTjxsOC7+2bHX2g4AoGZvt47g=="

        fun sha256(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(32 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }

        /** Maps the JVM's os.arch to the package architecture names used on the menu. */
        fun detectArch(osArch: String?): String = when (osArch?.lowercase()) {
            "aarch64", "arm64" -> "aarch64"
            "arm", "armv7l", "armv8l", "armeabi-v7a" -> "arm"
            "x86_64", "amd64" -> "x86_64"
            "x86", "i386", "i486", "i586", "i686" -> "i686"
            else -> osArch ?: "unknown"
        }
    }
}
