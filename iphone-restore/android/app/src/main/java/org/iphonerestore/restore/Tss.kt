package org.iphonerestore.restore

import java.io.IOException
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.UUID

/** What we know about the iPhone for a signing request. */
data class TssDevice(
    val ecid: Long,
    val cpid: Int,
    val bdid: Int,
    val apNonce: ByteArray? = null,   // from the device; random if unknown (good enough to check signing)
    val sepNonce: ByteArray? = null,
    val inDfu: Boolean = false,
)

sealed class TssResult {
    data class Signed(val apImg4Ticket: ByteArray, val response: Map<String, Any>) : TssResult()
    data class Refused(val status: Int, val message: String) : TssResult()
}

/**
 * Talks to Apple's signing server (TSS), like idevicerestore/libtatsu do.
 * Apple only returns a ticket for iOS versions it still signs.
 */
object Tss {
    private const val URL = "https://gs.apple.com/TSS/controller?action=2"

    /** Manifest entries that go in separate requests (baseband, secure element, etc.). */
    private val SEPARATE_PREFIXES = listOf(
        "BasebandFirmware", "SE,", "Savage,", "Yonkers,", "Rap,", "eUICC,", "Timer,", "Baobab,", "Ace3,",
    )

    fun buildRequest(identity: Map<String, Any>, dev: TssDevice): Map<String, Any> {
        val rnd = SecureRandom()
        val req = LinkedHashMap<String, Any>()
        req["@HostPlatformInfo"] = "mac"
        req["@VersionInfo"] = "libauthinstall-1033.0.2"
        req["@UUID"] = UUID.randomUUID().toString().uppercase()
        req["@ApImg4Ticket"] = true
        req["ApECID"] = dev.ecid
        req["ApChipID"] = dev.cpid.toLong()
        req["ApBoardID"] = dev.bdid.toLong()
        req["ApSecurityDomain"] = identity["ApSecurityDomain"].asHexOrLong() ?: 1L
        req["ApNonce"] = dev.apNonce ?: ByteArray(32).also(rnd::nextBytes)
        req["SepNonce"] = dev.sepNonce ?: ByteArray(20).also(rnd::nextBytes)
        req["ApProductionMode"] = true
        req["ApSecurityMode"] = true
        identity["UniqueBuildID"]?.let { req["UniqueBuildID"] = it }
        for ((k, v) in identity) {
            if (k.startsWith("Ap,") && (v is String || v is Boolean || v is Long)) req[k] = v
        }

        val params = mapOf(
            "ApRawProductionMode" to true, "ApCurrentProductionMode" to true,
            "ApRawSecurityMode" to true, "ApRequiresImage4" to true, "ApInRomDFU" to dev.inDfu,
        )
        for ((key, entryAny) in identity["Manifest"].asDict()) {
            val entry = entryAny.asDict()
            val info = entry["Info"].asDict()
            if (info.isEmpty()) continue
            if (SEPARATE_PREFIXES.any { key.startsWith(it) }) continue
            if (entry["Trusted"] == null) continue
            if (info["Personalize"] == false) continue          // e.g. ftap/rfta: not signed per device
            val out = LinkedHashMap(entry)
            out.remove("Info")
            info["RestoreRequestRules"].asList().forEach { applyRule(out, params, it.asDict()) }
            if (out["Trusted"] == true && out["Digest"] == null) out["Digest"] = ByteArray(0)
            req[key] = out
        }
        return req
    }

    private fun applyRule(entry: MutableMap<String, Any>, params: Map<String, Any>, rule: Map<String, Any>) {
        val conditions = rule["Conditions"].asDict()
        val matches = conditions.all { (k, v) -> params[k] == v }
        if (!matches) return
        for ((k, v) in rule["Actions"].asDict()) {
            if (v is Long && v == 255L) continue
            entry[k] = v
        }
    }

    fun send(request: Map<String, Any>): TssResult {
        val body = Plist.write(request)
        val c = Net.open(URL, appleRoot = true)
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
            c.setRequestProperty("Cache-Control", "no-cache")
            c.setRequestProperty("User-Agent", "InetURL/1.0")
            c.outputStream.use { it.write(body) }
            if (c.responseCode != 200) throw IOException("signing server returned HTTP ${c.responseCode}")
            val text = c.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8)
            return parseResponse(text)
        } finally {
            c.disconnect()
        }
    }

    /** Response looks like "STATUS=0&MESSAGE=SUCCESS&REQUEST_STRING=<plist>". */
    fun parseResponse(text: String): TssResult {
        val status = Regex("STATUS=(\\d+)").find(text)?.groupValues?.get(1)?.toInt() ?: -1
        val message = Regex("MESSAGE=([^&]*)").find(text)?.groupValues?.get(1)
            ?.let { URLDecoder.decode(it, "UTF-8") } ?: text.take(200)
        val idx = text.indexOf("REQUEST_STRING=")
        if (status != 0 || idx < 0) return TssResult.Refused(status, message)
        val plist = Plist.parse(text.substring(idx + "REQUEST_STRING=".length).toByteArray()).asDict()
        val ticket = plist["ApImg4Ticket"] as? ByteArray ?: return TssResult.Refused(status, "no ApImg4Ticket in reply")
        return TssResult.Signed(ticket, plist)
    }
}
