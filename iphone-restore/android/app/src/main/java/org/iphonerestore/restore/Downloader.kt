package org.iphonerestore.restore

import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest

/**
 * Resumable download with SHA-1 check. Keeps the partial file next to the
 * target as "<name>.part", so a dropped connection or app restart continues
 * from where it stopped.
 */
class Downloader(
    private val url: String,
    private val target: File,
    private val expectedSize: Long,
    private val expectedSha1: String?,
) {
    val partFile = File(target.parentFile, target.name + ".part")

    fun interface Progress { fun update(done: Long, total: Long, phase: String) }

    /** Returns true when the file is complete and verified, false if [shouldStop] asked to pause. */
    fun run(progress: Progress, shouldStop: () -> Boolean): Boolean {
        if (target.exists() && target.length() == expectedSize) return true
        target.parentFile?.mkdirs()
        var done = if (partFile.exists()) partFile.length() else 0L
        if (done > expectedSize) { partFile.delete(); done = 0 }

        if (done < expectedSize) {
            val c = Net.open(url)
            if (done > 0) c.setRequestProperty("Range", "bytes=$done-")
            val code = c.responseCode
            if (done > 0 && code == 200) done = 0              // server ignored Range: start over
            else if (code != 200 && code != 206) throw IOException("download failed: HTTP $code")
            RandomAccessFile(partFile, "rw").use { raf ->
                raf.setLength(done)
                raf.seek(done)
                c.inputStream.use { input ->
                    val buf = ByteArray(1 shl 20)
                    var lastReport = 0L
                    while (true) {
                        if (shouldStop()) { progress.update(done, expectedSize, "paused"); return false }
                        val n = input.read(buf)
                        if (n < 0) break
                        raf.write(buf, 0, n)
                        done += n
                        if (done - lastReport >= 4 shl 20) { lastReport = done; progress.update(done, expectedSize, "downloading") }
                    }
                }
            }
            c.disconnect()
            if (done != expectedSize) throw IOException("download ended early ($done of $expectedSize bytes)")
        }

        if (expectedSha1 != null) {
            progress.update(0, expectedSize, "verifying")
            val actual = sha1(partFile) { p -> progress.update(p, expectedSize, "verifying") }
            if (!actual.equals(expectedSha1, ignoreCase = true)) {
                partFile.delete()
                throw IOException("firmware is corrupt (SHA-1 mismatch), deleted it: please download again")
            }
        }
        if (!partFile.renameTo(target)) throw IOException("couldn't rename ${partFile.name}")
        progress.update(expectedSize, expectedSize, "done")
        return true
    }

    companion object {
        fun sha1(f: File, onProgress: (Long) -> Unit = {}): String {
            val md = MessageDigest.getInstance("SHA-1")
            FileInputStream(f).use { input ->
                val buf = ByteArray(1 shl 20)
                var total = 0L
                var last = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                    total += n
                    if (total - last >= 64 shl 20) { last = total; onProgress(total) }
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
