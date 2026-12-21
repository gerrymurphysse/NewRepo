package org.iphonerestore.restore

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Inflater

/**
 * Reads single files out of a zip on a web server using HTTP range requests,
 * so we can look inside a 12 GB IPSW without downloading it. Supports ZIP64.
 */
class RemoteZip(private val url: String) {
    data class Entry(
        val name: String, val method: Int, val compressedSize: Long,
        val size: Long, val localHeaderOffset: Long,
    )

    var totalSize: Long = -1
        private set
    val entries: Map<String, Entry> by lazy { readCentralDirectory() }

    private fun le(b: ByteArray) = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)

    private fun readCentralDirectory(): Map<String, Entry> {
        val (tail, total) = Net.tail(url, 65_536 + 22)
        totalSize = total
        val tailStart = total - tail.size
        val buf = le(tail)
        var eocd = -1
        for (i in tail.size - 22 downTo 0) if (buf.getInt(i) == 0x06054b50) { eocd = i; break }
        if (eocd < 0) throw IOException("not a zip file (no end-of-central-directory)")

        var cdSize = buf.getInt(eocd + 12).toLong() and 0xffffffffL
        var cdOffset = buf.getInt(eocd + 16).toLong() and 0xffffffffL
        val loc = eocd - 20
        if (loc >= 0 && buf.getInt(loc) == 0x07064b50) {           // ZIP64 locator
            val z64Offset = buf.getLong(loc + 8)
            val rec = if (z64Offset >= tailStart) {
                le(tail.copyOfRange((z64Offset - tailStart).toInt(), (z64Offset - tailStart).toInt() + 56))
            } else le(Net.range(url, z64Offset, z64Offset + 55).first)
            if (rec.getInt(0) != 0x06064b50) throw IOException("bad ZIP64 end record")
            cdSize = rec.getLong(40)
            cdOffset = rec.getLong(48)
        }

        val cd = if (cdOffset >= tailStart) tail.copyOfRange((cdOffset - tailStart).toInt(), (cdOffset - tailStart + cdSize).toInt())
        else Net.range(url, cdOffset, cdOffset + cdSize - 1).first
        val b = le(cd)
        val out = LinkedHashMap<String, Entry>()
        var p = 0
        while (p + 46 <= cd.size && b.getInt(p) == 0x02014b50) {
            val method = b.getShort(p + 10).toInt() and 0xffff
            var comp = b.getInt(p + 20).toLong() and 0xffffffffL
            var size = b.getInt(p + 24).toLong() and 0xffffffffL
            val nameLen = b.getShort(p + 28).toInt() and 0xffff
            val extraLen = b.getShort(p + 30).toInt() and 0xffff
            val commentLen = b.getShort(p + 32).toInt() and 0xffff
            var offset = b.getInt(p + 42).toLong() and 0xffffffffL
            val name = String(cd, p + 46, nameLen, Charsets.UTF_8)
            // ZIP64 extra field (id 1): only the fields that were 0xFFFFFFFF, in this order.
            var e = p + 46 + nameLen
            val end = e + extraLen
            while (e + 4 <= end) {
                val id = b.getShort(e).toInt() and 0xffff
                val len = b.getShort(e + 2).toInt() and 0xffff
                if (id == 1) {
                    var q = e + 4
                    if (size == 0xffffffffL) { size = b.getLong(q); q += 8 }
                    if (comp == 0xffffffffL) { comp = b.getLong(q); q += 8 }
                    if (offset == 0xffffffffL) { offset = b.getLong(q) }
                }
                e += 4 + len
            }
            out[name] = Entry(name, method, comp, size, offset)
            p += 46 + nameLen + extraLen + commentLen
        }
        return out
    }

    fun read(name: String): ByteArray {
        val e = entries[name] ?: throw IOException("$name not found in firmware")
        val lh = le(Net.range(url, e.localHeaderOffset, e.localHeaderOffset + 29).first)
        if (lh.getInt(0) != 0x04034b50) throw IOException("bad local header for $name")
        val dataStart = e.localHeaderOffset + 30 + (lh.getShort(26).toInt() and 0xffff) + (lh.getShort(28).toInt() and 0xffff)
        val raw = Net.range(url, dataStart, dataStart + e.compressedSize - 1).first
        return when (e.method) {
            0 -> raw
            8 -> {
                val inf = Inflater(true)
                inf.setInput(raw)
                val out = ByteArrayOutputStream(e.size.toInt())
                val chunk = ByteArray(64 * 1024)
                while (!inf.finished()) {
                    val n = inf.inflate(chunk)
                    if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break
                    out.write(chunk, 0, n)
                }
                inf.end()
                out.toByteArray().also { if (it.size.toLong() != e.size) throw IOException("$name: size mismatch") }
            }
            else -> throw IOException("$name: unsupported compression $e.method")
        }
    }
}
