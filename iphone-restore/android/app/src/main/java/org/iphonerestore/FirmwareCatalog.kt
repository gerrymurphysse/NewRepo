package org.iphonerestore

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class DeviceModel(val identifier: String, val name: String, val boardConfig: String)

data class Firmware(
    val version: String,
    val buildId: String,
    val sizeBytes: Long,
    val url: String,
    val signed: Boolean,
    val sha1: String?,
) {
    val fileName get() = url.substringAfterLast('/')
}

/**
 * Looks up the exact model and the iOS versions Apple currently signs, using
 * the public ipsw.me catalogue. Firmware URLs point at Apple's own servers.
 */
object FirmwareCatalog {
    private const val API = "https://api.ipsw.me/v4"

    private fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.setRequestProperty("Accept", "application/json")
        conn.setRequestProperty("User-Agent", "iPhoneRestore-Android/0.1")
        try {
            if (conn.responseCode != 200) error("HTTP ${conn.responseCode} from $url")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    suspend fun findModel(cpid: Int, bdid: Int): DeviceModel? = withContext(Dispatchers.IO) {
        val devices = JSONArray(get("$API/devices"))
        for (i in 0 until devices.length()) {
            val d = devices.getJSONObject(i)
            val boards = buildList<JSONObject> {
                add(d)
                d.optJSONArray("boards")?.let { b -> for (j in 0 until b.length()) add(b.getJSONObject(j)) }
            }
            val hit = boards.firstOrNull { it.optInt("cpid", -1) == cpid && it.optInt("bdid", -1) == bdid }
            if (hit != null) {
                return@withContext DeviceModel(
                    identifier = d.getString("identifier"),
                    name = d.getString("name"),
                    boardConfig = hit.optString("boardconfig", d.optString("boardconfig")),
                )
            }
        }
        null
    }

    suspend fun signedFirmwares(identifier: String): List<Firmware> = withContext(Dispatchers.IO) {
        val json = JSONObject(get("$API/device/$identifier?type=ipsw"))
        val list = json.getJSONArray("firmwares")
        (0 until list.length()).map { list.getJSONObject(it) }
            .map {
                Firmware(
                    version = it.getString("version"),
                    buildId = it.getString("buildid"),
                    sizeBytes = it.optLong("filesize"),
                    url = it.getString("url"),
                    signed = it.optBoolean("signed"),
                    sha1 = it.optString("sha1sum").takeIf { s -> s.length == 40 },
                )
            }
            .filter { it.signed }
    }
}
