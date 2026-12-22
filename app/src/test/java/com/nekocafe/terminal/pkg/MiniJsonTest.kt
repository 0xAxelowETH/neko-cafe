package com.nekocafe.terminal.pkg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MiniJsonTest {

    @Test
    fun parsesNestedStructures() {
        val v = MiniJson.parse("""{"a": [1, 2.5, "x\n\u00e9", true, null], "b": {"c": -3}}""") as Map<*, *>
        val a = v["a"] as List<*>
        assertEquals(1L, a[0])
        assertEquals(2.5, a[1])
        assertEquals("x\né", a[2])
        assertEquals(true, a[3])
        assertNull(a[4])
        assertEquals(-3L, (v["b"] as Map<*, *>)["c"])
    }

    @Test
    fun roundTrips() {
        val original = mapOf("name" to "q\"uote", "list" to listOf(1L, "two"), "ok" to false)
        assertEquals(original, MiniJson.parse(MiniJson.stringify(original)))
    }

    @Test(expected = MiniJson.ParseException::class)
    fun rejectsGarbage() {
        MiniJson.parse("{\"a\": }")
    }

    @Test
    fun parsesAnIndex() {
        val sha = "ABCDEF0123456789".repeat(4) // checksums may be upper case; they are stored lower case
        val index = PackageIndex.parse(
            """{"name":"Menu","packages":[{"name":"hello-neko","version":"1.0","description":"hi",
               "depends":["base"],"files":{"all":{"url":"h.tar.gz","sha256":"$sha","size":10}}}]}"""
        )
        val p = index["hello-neko"]!!
        assertEquals("1.0", p.version)
        assertEquals(listOf("base"), p.depends)
        assertEquals(sha.lowercase(), p.fileFor("aarch64")!!.sha256)
    }
}
