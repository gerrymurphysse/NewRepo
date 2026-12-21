package org.iphonerestore.restore

/** The parts of an IPSW's BuildManifest.plist we need. */
class BuildManifest(val root: Map<String, Any>) {
    val productVersion get() = root["ProductVersion"] as? String
    val productBuild get() = root["ProductBuildVersion"] as? String
    val identities: List<Map<String, Any>> get() = root["BuildIdentities"].asList().map { it.asDict() }

    /** The identity used for a full (erase) restore of this exact board. */
    fun eraseIdentity(cpid: Int, bdid: Int): Map<String, Any>? = identities.firstOrNull { id ->
        id["ApChipID"].asHexOrLong() == cpid.toLong() &&
            id["ApBoardID"].asHexOrLong() == bdid.toLong() &&
            id["Info"].asDict()["RestoreBehavior"] == "Erase"
    }

    companion object {
        fun parse(xml: ByteArray) = BuildManifest(Plist.parse(xml).asDict())
    }
}
