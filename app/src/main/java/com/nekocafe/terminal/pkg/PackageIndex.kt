package com.nekocafe.terminal.pkg

/**
 * The menu: an index.json published at the package source.
 *
 * ```json
 * {
 *   "name": "Neko Cafe main menu",
 *   "generated": 1766448000,
 *   "packages": [
 *     {
 *       "name": "hello-neko",
 *       "version": "1.0",
 *       "description": "Says hello from the barista",
 *       "depends": [],
 *       "files": {
 *         "all": { "url": "hello-neko-1.0-all.tar.gz", "sha256": "…", "size": 512 }
 *       }
 *     }
 *   ]
 * }
 * ```
 * "files" is keyed by architecture (aarch64, arm, x86_64, i686) or "all" for
 * architecture-independent packages. URLs may be relative to the index URL.
 * "generated" (optional, seconds since 1970) is when the menu was made; see [PackageManager.refresh].
 */
class PackageIndex(val title: String, val packages: Map<String, PackageInfo>, val generated: Long = 0) {

    operator fun get(name: String): PackageInfo? = packages[name]

    companion object {
        fun parse(json: String): PackageIndex {
            val root = MiniJson.parse(json) as? Map<*, *>
                ?: throw IllegalArgumentException("index.json must be a JSON object")
            val title = root["name"] as? String ?: "Neko Cafe menu"
            val list = root["packages"] as? List<*>
                ?: throw IllegalArgumentException("index.json has no \"packages\" list")
            val packages = LinkedHashMap<String, PackageInfo>()
            for (entry in list) {
                val p = entry as? Map<*, *> ?: continue
                val info = PackageInfo.fromJson(p)
                packages[info.name] = info
            }
            val generated = (root["generated"] as? Number)?.toLong()?.coerceAtLeast(0) ?: 0
            return PackageIndex(title, packages, generated)
        }
    }
}

class PackageFile(val url: String, val sha256: String, val size: Long)

class PackageInfo(
    val name: String,
    val version: String,
    val description: String,
    val depends: List<String>,
    val files: Map<String, PackageFile>,
) {
    /** The archive for [arch], falling back to an architecture-independent one. */
    fun fileFor(arch: String): PackageFile? = files[arch] ?: files["all"]

    companion object {
        // Names and versions end up in file names ($PREFIX/var/lib/neko/installed/<name>,
        // cache/<name>-<version>.tar.gz), so they may not contain '/', '..' tricks or newlines.
        private val NAME_PATTERN = Regex("^[a-z0-9][a-z0-9+._-]*$")
        private val VERSION_PATTERN = Regex("^[A-Za-z0-9][A-Za-z0-9+._~-]*$")
        private val SHA256_PATTERN = Regex("^[0-9a-f]{64}$")

        fun isValidName(name: String): Boolean = name.length <= 100 && NAME_PATTERN.matches(name)

        fun fromJson(p: Map<*, *>): PackageInfo {
            val name = p["name"] as? String ?: throw IllegalArgumentException("A package has no name")
            require(isValidName(name)) { "Invalid package name '$name'" }
            val version = p["version"]?.toString() ?: throw IllegalArgumentException("$name has no version")
            require(version.length <= 100 && VERSION_PATTERN.matches(version)) { "$name has an invalid version '$version'" }
            val description = p["description"] as? String ?: ""
            val depends = (p["depends"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
            for (d in depends) require(isValidName(d)) { "$name has an invalid dependency name '$d'" }
            val files = LinkedHashMap<String, PackageFile>()
            (p["files"] as? Map<*, *>)?.forEach { (arch, value) ->
                val f = value as? Map<*, *> ?: return@forEach
                val url = f["url"] as? String ?: return@forEach
                val sha = (f["sha256"] as? String)?.lowercase()
                    ?: throw IllegalArgumentException("$name ($arch) has no sha256 checksum")
                require(SHA256_PATTERN.matches(sha)) { "$name ($arch) has an invalid sha256 checksum" }
                val size = (f["size"] as? Number)?.toLong() ?: -1L
                files[arch.toString()] = PackageFile(url, sha, size)
            }
            return PackageInfo(name, version, description, depends, files)
        }
    }
}
