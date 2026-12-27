package ru.fhnb.coffeetime

import org.junit.Assert.*
import org.junit.Rule as JunitRule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class ReleasesTest {
    @get:JunitRule val folder = TemporaryFolder()
    private val sha = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    private val body = """
        {"tag_name":"v1.0.11","draft":false,"prerelease":false,
         "published_at":"2026-10-01T12:00:00Z","body":"Notes",
         "assets":[{"name":"Coffee-Time-1.0.11.apk","size":3,"digest":"sha256:$sha",
         "browser_download_url":"https://github.com/$REPO/releases/download/v1.0.11/Coffee-Time-1.0.11.apk"}]}
    """.trimIndent()

    @Test fun onlyNewStableVersions() {
        assertEquals("Notes", latest(9) { body }?.notes)
        assertNull(latest(11) { body })
        assertNull(latest(12) { body })
        assertNull(latest(1) { body.replace("false", "true") })
        assertNull(latest(1) { null })
        assertThrows(IOException::class.java) { latest(1) { throw IOException() } }
    }

    @Test fun rejectsWrongAssetHostOrMissingApk() {
        assertThrows(IllegalArgumentException::class.java) {
            parseRelease(body.replace("github.com", "example.com"), 1)
        }
        assertThrows(NoSuchElementException::class.java) { parseRelease(body.replace(".apk", ".zip"), 1) }
    }

    @Test fun verifiesBytesAndProgress() {
        val target = folder.newFile()
        val release = parseRelease(body, 1)!!
        var progress = 0
        copyVerified("abc".byteInputStream(), target, release) { progress = it }
        assertEquals(100, progress)
        assertEquals("abc", target.readText())
        for (invalid in listOf("bad", "ab", "abcd")) {
            assertThrows(IllegalArgumentException::class.java) {
                copyVerified(invalid.byteInputStream(), target, release) {}
            }
        }
    }

    @Test fun requiresPackageVersionAndSameSigner() {
        val pkg = "ru.fhnb.coffeetime"
        fun verify(id: String, code: Long, cert: String) =
            validUpdate(id, code, setOf(cert), pkg, 11, setOf("trusted"))
        assertTrue(verify(pkg, 11, "trusted"))
        assertFalse(verify(pkg, 10, "trusted"))
        assertFalse(verify("other", 11, "trusted"))
        assertFalse(verify(pkg, 11, "other"))
    }
}
