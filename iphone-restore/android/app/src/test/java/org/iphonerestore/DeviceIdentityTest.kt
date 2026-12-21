package org.iphonerestore

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceIdentityTest {
    @Test
    fun parsesRecoveryModeIdentity() {
        // Format as reported by an iPhone 12 in recovery mode (ECID/serial made up).
        val id = DeviceIdentity.parse(
            "05ac:1281|SDOM:01 CPID:8101 CPRV:11 CPFM:03 SCEP:01 BDID:0C ECID:0001122334455667 IBFL:3D SRNM:[ABCDEFGHIJKL]"
        )
        assertEquals(AppleMode.RECOVERY, id.mode)
        assertEquals(0x8101, id.cpid)
        assertEquals(0x0C, id.bdid)
        assertEquals("0001122334455667", id.ecid)
        assertEquals("ABCDEFGHIJKL", id.serialNumber)
        assertEquals("A14", id.chipName)
    }

    @Test
    fun parsesDfuIdentity() {
        val id = DeviceIdentity.parse(
            "05ac:1227|CPID:8101 CPRV:11 CPFM:03 SCEP:01 BDID:0C ECID:0001122334455667 IBFL:3C SRTG:[iBoot-4479.0.0.100.4]"
        )
        assertEquals(AppleMode.DFU, id.mode)
        assertEquals("iBoot-4479.0.0.100.4", id.fields["SRTG"])
    }

    @Test
    fun normalModeHasNoChipFields() {
        val id = DeviceIdentity.parse("05ac:12a8|00008101001122334455667E")
        assertEquals(AppleMode.NORMAL, id.mode)
        assertEquals(null, id.cpid)
    }
}
