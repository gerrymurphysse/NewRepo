package org.iphonerestore

import kotlinx.coroutines.runBlocking
import org.iphonerestore.restore.BuildManifest
import org.iphonerestore.restore.Downloader
import org.iphonerestore.restore.Net
import org.iphonerestore.restore.RemoteZip
import org.iphonerestore.restore.Tss
import org.iphonerestore.restore.TssDevice
import org.iphonerestore.restore.TssResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/** Talks to ipsw.me, Apple's CDN and Apple's signing server. Run with ONLINE_TESTS=1. */
class OnlineRestoreTest {
    private val online = System.getenv("ONLINE_TESTS") == "1"

    private fun latestFirmware() = runBlocking {
        val model = FirmwareCatalog.findModel(0x8101, 0x0C)
        assertEquals("iPhone13,2", model?.identifier)
        FirmwareCatalog.signedFirmwares(model!!.identifier).first()
    }

    @Test
    fun readsManifestAndAppleSigns() {
        assumeTrue(online)
        val fw = latestFirmware()
        val zip = RemoteZip(fw.url)
        val xml = zip.read("BuildManifest.plist")
        println("IPSW ${zip.totalSize} bytes, ${zip.entries.size} entries, BuildManifest ${xml.size} bytes")
        val manifest = BuildManifest.parse(xml)
        assertEquals(fw.version, manifest.productVersion)
        val identity = manifest.eraseIdentity(0x8101, 0x0C)
        assertNotNull("no erase identity for iPhone 12", identity)

        // Made-up ECID: Apple signs any ECID; this only checks the request is well-formed.
        val req = Tss.buildRequest(identity!!, TssDevice(ecid = 0x1122334455667L, cpid = 0x8101, bdid = 0x0C))
        println("TSS request with ${req.size} keys: " + req.keys.filter { !it.startsWith("@") }.joinToString())
        when (val r = Tss.send(req)) {
            is TssResult.Signed -> println("Apple signed iOS ${fw.version}: ticket ${r.apImg4Ticket.size} bytes")
            is TssResult.Refused -> throw AssertionError("Apple refused: ${r.status} ${r.message}")
        }
    }

    @Test
    fun downloadResumes() {
        assumeTrue(online)
        val fw = latestFirmware()
        val dir = createTempDirectory()
        val dl = Downloader(fw.url, File(dir, "fw.ipsw"), fw.sizeBytes, null)
        val p = Downloader.Progress { _, _, _ -> }
        dl.run(p) { dl.partFile.length() > 6L shl 20 }
        val first = dl.partFile.length()
        dl.run(p) { dl.partFile.length() > 14L shl 20 }
        val second = dl.partFile.length()
        assertTrue(second > first)
        val expected = Net.range(fw.url, 0, second - 1).first
        fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-1").digest(b).joinToString("") { "%02x".format(it) }
        assertEquals(sha(expected), sha(dl.partFile.readBytes()))
        println("Resumed download OK: $first then $second bytes, content matches")
        dir.deleteRecursively()
    }

    private fun createTempDirectory(): File =
        kotlin.io.path.createTempDirectory("dl").toFile()
}
