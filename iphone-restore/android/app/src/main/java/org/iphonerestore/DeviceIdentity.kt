package org.iphonerestore

enum class AppleMode(val label: String) {
    DFU("DFU"), RECOVERY("Recovery"), NORMAL("Normal (booted)"), OTHER("Unknown");

    companion object {
        fun fromProductId(pid: Int): AppleMode = when (pid) {
            0x1227 -> DFU
            in 0x1280..0x1283 -> RECOVERY
            in 0x1290..0x12AF -> NORMAL
            else -> OTHER
        }
    }
}

/** What an iPhone reports over USB. In DFU/recovery the serial string holds
 *  "CPID:8101 CPRV:11 ... BDID:0C ECID:... SRNM:[...]" */
data class DeviceIdentity(
    val vendorId: Int,
    val productId: Int,
    val raw: String,
    val fields: Map<String, String>,
) {
    val mode get() = AppleMode.fromProductId(productId)
    val cpid get() = fields["CPID"]?.toIntOrNull(16)
    val bdid get() = fields["BDID"]?.toIntOrNull(16)
    val ecid get() = fields["ECID"]
    val serialNumber get() = fields["SRNM"]
    val ecidValue: Long? get() = ecid?.toULongOrNull(16)?.toLong()
    val apNonce: ByteArray? get() = fields["NONC"]?.hexToBytesOrNull()
    val sepNonce: ByteArray? get() = fields["SNON"]?.hexToBytesOrNull()

    /** Adds fields found in other USB strings (iBoot's nonce string). */
    fun withExtra(text: String): DeviceIdentity =
        copy(fields = fields + FIELD.findAll(text).associate { m ->
            m.groupValues[1] to m.groupValues[2].removePrefix("[").removeSuffix("]")
        })
    val chipName get() = cpid?.let { CHIPS[it]?.first }
    val chipFamily get() = cpid?.let { CHIPS[it]?.second }

    companion object {
        private fun String.hexToBytesOrNull(): ByteArray? =
            if (length % 2 != 0 || any { it.digitToIntOrNull(16) == null }) null
            else ByteArray(length / 2) { substring(it * 2, it * 2 + 2).toInt(16).toByte() }

        private val FIELD = Regex("""([A-Z]{3,4}):(\[[^\]]*\]|\S+)""")

        fun parse(native: String): DeviceIdentity {
            val (ids, raw) = native.split('|', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
            val (vid, pid) = ids.split(':').map { it.toInt(16) }
            val fields = FIELD.findAll(raw).associate { m ->
                m.groupValues[1] to m.groupValues[2].removePrefix("[").removeSuffix("]")
            }
            return DeviceIdentity(vid, pid, raw, fields)
        }

        /** Offline fallback when the online model lookup is unavailable. */
        val CHIPS: Map<Int, Pair<String, String>> = mapOf(
            0x8960 to ("A7" to "iPhone 5s"),
            0x7000 to ("A8" to "iPhone 6, 6 Plus"),
            0x8000 to ("A9" to "iPhone 6s, 6s Plus, SE (1st gen)"),
            0x8003 to ("A9" to "iPhone 6s, 6s Plus, SE (1st gen)"),
            0x8010 to ("A10" to "iPhone 7, 7 Plus"),
            0x8015 to ("A11" to "iPhone 8, 8 Plus, X"),
            0x8020 to ("A12" to "iPhone XS, XS Max, XR"),
            0x8030 to ("A13" to "iPhone 11 series, SE (2nd gen)"),
            0x8101 to ("A14" to "iPhone 12 series"),
            0x8110 to ("A15" to "iPhone 13 series, 14, 14 Plus, SE (3rd gen)"),
            0x8120 to ("A16" to "iPhone 14 Pro/Pro Max, 15, 15 Plus"),
            0x8130 to ("A17 Pro" to "iPhone 15 Pro/Pro Max"),
        )
    }
}
