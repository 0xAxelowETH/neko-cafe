package com.nekocafe.terminal.pkg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.util.Base64
import java.util.zip.GZIPOutputStream

class PackageManagerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var repo: File
    private lateinit var prefix: File
    private lateinit var pm: PackageManager
    private val packages = ArrayList<Map<String, Any?>>()

    @Before
    fun setUp() {
        repo = tmp.newFolder("repo")
        prefix = tmp.newFolder("usr")
        pm = PackageManager(
            prefix = prefix,
            arch = "aarch64",
            extractor = TarExtractor(prefix) { _, _ -> error("no symlinks in tests") },
        )
        pm.setSource(repo.toURI().toString())
    }

    // ---- helpers to publish a test menu ----

    private fun tarGz(vararg entries: Pair<String, String>): ByteArray {
        val bytes = ByteArrayOutputStream()
        GZIPOutputStream(bytes).use { gz ->
            for ((name, content) in entries) {
                val data = content.toByteArray()
                val header = ByteArray(512)
                fun put(offset: Int, s: String) = s.toByteArray().copyInto(header, offset)
                put(0, name)
                put(100, "0000755\u0000")
                put(124, String.format("%011o\u0000", data.size))
                header[156] = '0'.code.toByte()
                put(257, "ustar\u0000")
                gz.write(header)
                gz.write(data)
                val pad = (512 - data.size % 512) % 512
                gz.write(ByteArray(pad))
            }
            gz.write(ByteArray(1024))
        }
        return bytes.toByteArray()
    }

    private fun sha256(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun publish(
        name: String, version: String, depends: List<String> = emptyList(),
        arch: String = "all", archive: ByteArray, checksum: String = sha256(archive),
    ) {
        val fileName = "$name-$version-$arch.tar.gz"
        File(repo, fileName).writeBytes(archive)
        packages.removeAll { it["name"] == name }
        packages.add(
            mapOf(
                "name" to name, "version" to version, "description" to "$name package",
                "depends" to depends,
                "files" to mapOf(arch to mapOf("url" to fileName, "sha256" to checksum, "size" to archive.size)),
            )
        )
        File(repo, "index.json").writeText(MiniJson.stringify(mapOf("name" to "Test menu", "packages" to packages)))
    }

    // ---- tests ----

    @Test
    fun ordersAPackage() {
        publish("hello", "1.0", archive = tarGz("./bin/hello" to "#!/system/bin/sh\necho hi\n"))
        pm.refresh()
        val served = pm.order(listOf("hello"))
        assertEquals(listOf("hello"), served.map { it.name })
        val bin = File(prefix, "bin/hello")
        assertEquals("#!/system/bin/sh\necho hi\n", bin.readText())
        assertTrue(bin.canExecute())
        assertEquals(mapOf("hello" to "1.0"), pm.installed())
    }

    @Test
    fun listsFilesOfAnInstalledPackageAndCleansLeftovers() {
        publish("hello", "1.0", archive = tarGz("./bin/hello" to "hi\n", "./share/hello/README" to "x"))
        pm.refresh()
        pm.order(listOf("hello"))
        assertEquals(setOf("bin/hello", "share/hello/README"), pm.filesOf("hello").toSet())
        assertTrue(pm.filesOf("missing").isEmpty())
        assertTrue(pm.filesOf("../hello").isEmpty())

        assertEquals(0L, pm.clean())
        val leftover = File(prefix, "var/lib/neko/cache/old-1.0.tar.gz")
        leftover.parentFile!!.mkdirs()
        leftover.writeText("12345")
        assertEquals(5L, pm.clean())
        assertTrue(!leftover.exists())
    }

    @Test
    fun installsDependenciesFirst() {
        publish("libcat", "2.0", archive = tarGz("lib/libcat.so" to "lib"))
        publish("purr", "1.0", depends = listOf("libcat"), archive = tarGz("bin/purr" to "purr"))
        pm.refresh()
        val served = pm.order(listOf("purr"))
        assertEquals(listOf("libcat", "purr"), served.map { it.name })
        assertTrue(File(prefix, "lib/libcat.so").exists())
    }

    @Test
    fun skipsWhatIsAlreadyInstalled() {
        publish("hello", "1.0", archive = tarGz("bin/hello" to "hi"))
        pm.refresh()
        pm.order(listOf("hello"))
        assertTrue(pm.order(listOf("hello")).isEmpty())
        assertEquals(1, pm.order(listOf("hello"), reinstall = true).size)
    }

    @Test
    fun rejectsChecksumMismatch() {
        publish("evil", "1.0", archive = tarGz("bin/evil" to "x"), checksum = "0".repeat(64))
        pm.refresh()
        try {
            pm.order(listOf("evil"))
            fail("should have rejected the bad checksum")
        } catch (e: NekoException) {
            assertTrue(e.message!!.contains("Checksum mismatch"))
        }
        assertFalse(File(prefix, "bin/evil").exists())
        assertTrue(pm.installed().isEmpty())
    }

    @Test
    fun rejectsPathTraversal() {
        publish("sneaky", "1.0", archive = tarGz("../../escape.txt" to "gotcha"))
        pm.refresh()
        try {
            pm.order(listOf("sneaky"))
            fail("should have rejected the unsafe path")
        } catch (e: NekoException) {
            assertTrue(e.message!!.contains("unsafe"))
        }
        assertFalse(File(tmp.root, "escape.txt").exists())
        assertFalse(File(prefix.parentFile, "escape.txt").exists())
    }

    @Test
    fun unknownPackageIsReported() {
        publish("hello", "1.0", archive = tarGz("bin/hello" to "hi"))
        pm.refresh()
        try {
            pm.order(listOf("nope"))
            fail()
        } catch (e: NekoException) {
            assertTrue(e.message!!.contains("not on the menu"))
        }
    }

    @Test
    fun wrongArchitectureIsReported() {
        publish("x86only", "1.0", arch = "x86_64", archive = tarGz("bin/x" to "x"))
        pm.refresh()
        try {
            pm.order(listOf("x86only"))
            fail()
        } catch (e: NekoException) {
            assertTrue(e.message!!.contains("not available for this device"))
        }
    }

    @Test
    fun upgradeReplacesFilesAndDropsStaleOnes() {
        publish("tool", "1.0", archive = tarGz("bin/tool" to "v1", "share/tool/old.txt" to "old"))
        pm.refresh()
        pm.order(listOf("tool"))
        publish("tool", "2.0", archive = tarGz("bin/tool" to "v2"))
        pm.refresh()
        assertEquals(listOf("tool"), pm.upgradable().map { it.name })
        pm.order(pm.upgradable().map { it.name })
        assertEquals("v2", File(prefix, "bin/tool").readText())
        assertFalse(File(prefix, "share/tool/old.txt").exists())
        assertFalse(File(prefix, "share").exists()) // empty dirs cleaned up
        assertEquals("2.0", pm.installed()["tool"])
    }

    @Test
    fun removeDeletesFilesAndRespectsDependents() {
        publish("libcat", "2.0", archive = tarGz("lib/libcat.so" to "lib"))
        publish("purr", "1.0", depends = listOf("libcat"), archive = tarGz("bin/purr" to "purr"))
        pm.refresh()
        pm.order(listOf("purr"))
        try {
            pm.remove("libcat")
            fail("libcat is needed by purr")
        } catch (e: NekoException) {
            assertTrue(e.message!!.contains("needed by: purr"))
        }
        pm.remove("purr")
        pm.remove("libcat")
        assertFalse(File(prefix, "bin/purr").exists())
        assertFalse(File(prefix, "lib/libcat.so").exists())
        assertTrue(pm.installed().isEmpty())
    }

    @Test
    fun searchMatchesNameAndDescription() {
        publish("hello", "1.0", archive = tarGz("bin/hello" to "hi"))
        publish("purr", "1.0", archive = tarGz("bin/purr" to "purr"))
        pm.refresh()
        assertEquals(listOf("hello", "purr"), pm.search(null).map { it.name })
        assertEquals(listOf("purr"), pm.search("PUR").map { it.name })
    }

    @Test
    fun missingSourceGivesHelpfulMessage() {
        val fresh = PackageManager(tmp.newFolder("other"), "aarch64")
        try {
            fresh.index()
            fail()
        } catch (e: NekoException) {
            assertTrue(e.message!!.contains("neko source"))
        }
    }

    /** The menu produced by tools/neko-repo/build.sh (real GNU tar output). */
    @Test
    fun installsFromTheSampleMenuBuiltByTheRepoTool() {
        val sample = File(javaClass.getResource("/sample-menu/index.json")!!.toURI()).parentFile!!
        pm.setSource(sample.toURI().toString())
        pm.refresh()
        assertEquals(listOf("hello-neko"), pm.search(null).map { it.name })
        pm.order(listOf("hello-neko"))
        val script = File(prefix, "bin/hello-neko")
        assertTrue(script.readText().startsWith("#!/system/bin/sh"))
        assertTrue(script.canExecute())
        assertEquals("1.0", pm.installed()["hello-neko"])
    }

    /** An archive whose single file is cut short: the header promises more data than follows. */
    private fun truncatedTarGz(name: String, claimedSize: Int, data: String): ByteArray {
        val bytes = ByteArrayOutputStream()
        GZIPOutputStream(bytes).use { gz ->
            val header = ByteArray(512)
            fun put(offset: Int, s: String) = s.toByteArray().copyInto(header, offset)
            put(0, name)
            put(100, "0000755\u0000")
            put(124, String.format("%011o\u0000", claimedSize))
            header[156] = '0'.code.toByte()
            put(257, "ustar\u0000")
            gz.write(header)
            gz.write(data.toByteArray())
        }
        return bytes.toByteArray()
    }

    @Test
    fun aFailedUpgradeKeepsTheOldFileIntact() {
        publish("tool", "1.0", archive = tarGz("bin/tool" to "v1"))
        pm.refresh()
        pm.order(listOf("tool"))
        publish("tool", "2.0", archive = truncatedTarGz("bin/tool", claimedSize = 5000, data = "v2 but cut"))
        pm.refresh()
        try {
            pm.order(listOf("tool"))
            fail("a truncated archive must not install")
        } catch (_: Exception) {
        }
        assertEquals("v1", File(prefix, "bin/tool").readText())
        assertEquals("1.0", pm.installed()["tool"])
        assertEquals(listOf("tool"), File(prefix, "bin").list()!!.toList()) // no temporary file left
    }

    @Test
    fun upgradeLeavesNoTemporaryFiles() {
        publish("tool", "1.0", archive = tarGz("bin/tool" to "v1"))
        pm.refresh()
        pm.order(listOf("tool"))
        publish("tool", "2.0", archive = tarGz("bin/tool" to "v2"))
        pm.refresh()
        pm.order(listOf("tool"))
        assertEquals("v2", File(prefix, "bin/tool").readText())
        assertTrue(File(prefix, "bin/tool").canExecute())
        assertEquals(listOf("tool"), File(prefix, "bin").list()!!.toList())
    }

    private fun assertMenuRejected(packageJson: String, expected: String) {
        File(repo, "index.json").writeText("{\"name\":\"Bad menu\",\"packages\":[$packageJson]}")
        try {
            pm.refresh()
            fail("the menu should have been rejected")
        } catch (e: NekoException) {
            assertTrue(e.message, e.message!!.contains(expected))
        }
    }

    @Test
    fun rejectsVersionsThatCouldEscapeTheCacheFolder() {
        val sha = "0".repeat(64)
        assertMenuRejected(
            """{"name":"x","version":"1.0/../../../evil","files":{"all":{"url":"x.tar.gz","sha256":"$sha"}}}""",
            "invalid version",
        )
        assertMenuRejected(
            """{"name":"x","version":"1.0\nfake","files":{"all":{"url":"x.tar.gz","sha256":"$sha"}}}""",
            "invalid version",
        )
    }

    @Test
    fun rejectsBadDependencyNamesAndChecksums() {
        assertMenuRejected(
            """{"name":"x","version":"1","depends":["../y"],"files":{"all":{"url":"x.tar.gz","sha256":"${"0".repeat(64)}"}}}""",
            "invalid dependency name",
        )
        assertMenuRejected(
            """{"name":"x","version":"1","files":{"all":{"url":"x.tar.gz","sha256":"abc"}}}""",
            "invalid sha256",
        )
    }

    @Test
    fun removeRefusesNamesThatPointOutsideTheInstalledList() {
        publish("hello", "1.0", archive = tarGz("bin/hello" to "hi"))
        pm.refresh()
        pm.order(listOf("hello"))
        for (bad in listOf("../index.json", "../../etc/neko/sources", "", "HELLO")) {
            try {
                pm.remove(bad)
                fail("'$bad' should not be removable")
            } catch (e: NekoException) {
                assertTrue(e.message!!.contains("is not installed"))
            }
        }
        assertTrue(File(prefix, "etc/neko/sources").exists())
        assertTrue(File(prefix, "bin/hello").exists())
    }

    /** The same sample package packed by bsdtar (macOS / Windows tar.exe): ustar format, no exec bits. */
    @Test
    fun installsFromAMenuPackedWithBsdtar() {
        val sample = File(javaClass.getResource("/sample-menu-bsdtar/index.json")!!.toURI()).parentFile!!
        pm.setSource(sample.toURI().toString())
        pm.refresh()
        pm.order(listOf("hello-neko"))
        val script = File(prefix, "bin/hello-neko")
        assertTrue(script.readText().startsWith("#!/system/bin/sh"))
        assertTrue(script.canExecute()) // bin/ is always made executable
    }

    @Test
    fun hardLinksAreInstalledAsCopies() {
        fun header(name: String, type: Char, size: Int, link: String = ""): ByteArray {
            val h = ByteArray(512)
            fun put(offset: Int, s: String) = s.toByteArray().copyInto(h, offset)
            put(0, name)
            put(100, "0000755\u0000")
            put(124, String.format("%011o\u0000", size))
            h[156] = type.code.toByte()
            put(157, link)
            put(257, "ustar\u0000")
            return h
        }
        val data = "#!/system/bin/sh\necho purr\n".toByteArray()
        val bytes = ByteArrayOutputStream()
        GZIPOutputStream(bytes).use { gz ->
            gz.write(header("bin/purr", '0', data.size))
            gz.write(data)
            gz.write(ByteArray((512 - data.size % 512) % 512))
            gz.write(header("bin/meow", '1', 0, link = "bin/purr"))
            gz.write(ByteArray(1024))
        }
        publish("purr", "1.0", archive = bytes.toByteArray())
        pm.refresh()
        pm.order(listOf("purr"))
        assertEquals(String(data), File(prefix, "bin/meow").readText())
        assertTrue(File(prefix, "bin/meow").canExecute())
        pm.remove("purr")
        assertFalse(File(prefix, "bin/meow").exists()) // the copy is tracked like any other file
    }

    @Test
    fun hardLinkToAFileOutsideTheArchiveIsRefused() {
        File(prefix, "etc").mkdirs()
        File(prefix, "etc/secret").writeText("not part of the package")
        val bytes = ByteArrayOutputStream()
        GZIPOutputStream(bytes).use { gz ->
            val h = ByteArray(512)
            fun put(offset: Int, s: String) = s.toByteArray().copyInto(h, offset)
            put(0, "bin/leak")
            put(100, "0000644\u0000")
            put(124, String.format("%011o\u0000", 0))
            h[156] = '1'.code.toByte()
            put(157, "etc/secret")
            put(257, "ustar\u0000")
            gz.write(h)
            gz.write(ByteArray(1024))
        }
        publish("leak", "1.0", archive = bytes.toByteArray())
        pm.refresh()
        try {
            pm.order(listOf("leak"))
            fail("a hard link must only point inside the same archive")
        } catch (_: Exception) {
        }
        assertFalse(File(prefix, "bin/leak").exists())
    }

    @Test
    fun detectsArchitectures() {
        assertEquals("aarch64", PackageManager.detectArch("aarch64"))
        assertEquals("arm", PackageManager.detectArch("armv8l"))
        assertEquals("x86_64", PackageManager.detectArch("x86_64"))
        assertEquals("i686", PackageManager.detectArch("i686"))
    }

    // ---- signed menus ----

    private fun newKey(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()

    private fun KeyPair.publicB64(): String = Base64.getEncoder().encodeToString(public.encoded)

    private fun sign(key: KeyPair, data: ByteArray): ByteArray =
        Signature.getInstance("SHA256withECDSA").run { initSign(key.private); update(data); sign() }

    private fun signedManager(key: KeyPair): PackageManager {
        val signed = PackageManager(
            prefix = prefix,
            arch = "aarch64",
            extractor = TarExtractor(prefix) { _, _ -> error("no symlinks in tests") },
            signingKeys = mapOf(pm.source()!! to key.publicB64()),
        )
        assertTrue(signed.isSignedSource())
        return signed
    }

    @Test
    fun acceptsAMenuWithAValidSignature() {
        val key = newKey()
        publish("hello", "1.0", archive = tarGz("bin/hello" to "hi"))
        val index = File(repo, "index.json")
        File(repo, "index.json.sig").writeBytes(sign(key, index.readBytes()))
        assertEquals(setOf("hello"), signedManager(key).refresh().packages.keys)
    }

    @Test
    fun refusesATamperedOrUnsignedMenu() {
        val key = newKey()
        publish("hello", "1.0", archive = tarGz("bin/hello" to "hi"))
        val index = File(repo, "index.json")
        val signed = signedManager(key)

        // No signature at all.
        try {
            signed.refresh(); fail("an unsigned menu must be refused")
        } catch (e: NekoException) {
            assertTrue(e.message!!, e.message!!.contains("signature"))
        }

        // Signed, then changed.
        File(repo, "index.json.sig").writeBytes(sign(key, index.readBytes()))
        index.writeText(index.readText().replace("hello package", "evil package"))
        try {
            signed.refresh(); fail("a changed menu must be refused")
        } catch (e: NekoException) {
            assertTrue(e.message!!, e.message!!.contains("not valid"))
        }

        // Signed with another key.
        File(repo, "index.json.sig").writeBytes(sign(newKey(), index.readBytes()))
        try {
            signed.refresh(); fail("a menu signed with another key must be refused")
        } catch (_: NekoException) {
        }
        assertFalse(File(prefix, "var/lib/neko/index.json").exists())
    }

    @Test
    fun refusesAnOlderSignedMenu() {
        val key = newKey()
        val signed = signedManager(key)
        val index = File(repo, "index.json")
        fun serve(generated: Long) {
            index.writeText(MiniJson.stringify(mapOf("name" to "Test menu", "generated" to generated, "packages" to packages)))
            File(repo, "index.json.sig").writeBytes(sign(key, index.readBytes()))
        }
        publish("hello", "1.0", archive = tarGz("bin/hello" to "hi"))
        serve(2000)
        assertEquals(2000L, signed.refresh().generated)

        serve(1000) // an old menu, validly signed, served again
        try {
            signed.refresh(); fail("an older menu must be refused")
        } catch (e: NekoException) {
            assertTrue(e.message!!, e.message!!.contains("older"))
        }
        assertEquals(2000L, signed.index().generated) // the newer one is kept

        serve(3000)
        assertEquals(3000L, signed.refresh().generated)
    }

    @Test
    fun stopsADownloadLargerThanTheMenuSays() {
        val archive = tarGz("bin/hello" to "x".repeat(5000))
        publish("hello", "1.0", archive = archive)
        val index = File(repo, "index.json")
        index.writeText(index.readText().replace("\"size\":${archive.size}", "\"size\":10"))
        pm.refresh()
        try {
            pm.order(listOf("hello")); fail("an oversized download must be stopped")
        } catch (e: NekoException) {
            assertTrue(e.message!!, e.message!!.contains("larger than expected"))
        }
        assertFalse(File(prefix, "bin/hello").exists())
    }

    @Test
    fun aBrokenConnectionIsTriedAgainButAMissingFileIsNot() {
        val saved = UrlFetcher.retryDelaysMs
        UrlFetcher.retryDelaysMs = longArrayOf(0, 0)
        try {
            // A local port with nothing listening: the connection fails every time.
            val dest = tmp.newFile("out")
            val start = System.nanoTime()
            try {
                UrlFetcher.download("http://127.0.0.1:9/menu.json", dest) { _, _ -> }
                fail("nothing listens there")
            } catch (_: java.io.IOException) {
            }
            // A missing file fails at once, without retry pauses.
            UrlFetcher.retryDelaysMs = longArrayOf(60_000, 60_000)
            try {
                UrlFetcher.download(File(repo, "missing.json").toURI().toString(), dest) { _, _ -> }
                fail("the file does not exist")
            } catch (_: java.io.FileNotFoundException) {
            }
            assertTrue((System.nanoTime() - start) / 1_000_000 < 30_000)
        } finally {
            UrlFetcher.retryDelaysMs = saved
        }
    }

    @Test
    fun otherSourcesNeedNoSignature() {
        publish("hello", "1.0", archive = tarGz("bin/hello" to "hi"))
        assertFalse(pm.isSignedSource())
        assertEquals(setOf("hello"), pm.refresh().packages.keys)
    }

    @Test
    fun officialKeyMatchesTheRepository() {
        // The public key built into the app must be the one the menu build signs for.
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "tools/neko-repo/menu-signing.pub.pem").exists()) dir = dir.parentFile
        val pem = File(dir ?: error("repository root not found"), "tools/neko-repo/menu-signing.pub.pem").readText()
        val body = pem.lines().filter { !it.startsWith("-----") }.joinToString("")
        assertEquals(body, PackageManager.OFFICIAL_KEY)
        assertEquals(PackageManager.OFFICIAL_SOURCE, com.nekocafe.terminal.ShellEnvironment.DEFAULT_SOURCE)
    }

    @Test
    fun decodesBase64LikeTheJdk() {
        for (n in 0..40) {
            val data = ByteArray(n) { (it * 37 + n).toByte() }
            val text = Base64.getEncoder().encodeToString(data)
            assertTrue(data.contentEquals(MenuSignature.decodeBase64(text)))
            assertTrue(data.contentEquals(MenuSignature.decodeBase64(Base64.getMimeEncoder(8, "\n".toByteArray()).encodeToString(data))))
        }
    }
}
