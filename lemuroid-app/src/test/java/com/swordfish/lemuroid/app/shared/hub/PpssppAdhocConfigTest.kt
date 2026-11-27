package com.swordfish.lemuroid.app.shared.hub

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PpssppAdhocConfigTest {
    @Test
    fun buildSessionCoreVariablesForNamedHosts() {
        val socomVars =
            PpssppAdhocDirectoryClient.buildSessionCoreVariablesForIp(
                adhocHost = "socom.cc",
                resolvedIpv4 = null,
                macAddress = "02:ab:cd:ef:12:34",
                enableBuiltinServer = false,
            )
        assertEquals("enabled", socomVars["ppsspp_enable_wlan"])
        assertEquals("socom.cc", socomVars["ppsspp_change_pro_ad_hoc_server_address"])
        assertEquals("disabled", socomVars["ppsspp_enable_builtin_pro_ad_hoc_server"])
        assertNull(socomVars["ppsspp_pro_ad_hoc_server_address01"])

        val localhostVars =
            PpssppAdhocDirectoryClient.buildSessionCoreVariablesForIp(
                adhocHost = "localhost",
                resolvedIpv4 = "127.0.0.1",
                macAddress = "02:ab:cd:ef:12:34",
                enableBuiltinServer = true,
            )
        assertEquals("enabled", localhostVars["ppsspp_enable_wlan"])
        assertEquals("localhost", localhostVars["ppsspp_change_pro_ad_hoc_server_address"])
        assertEquals("enabled", localhostVars["ppsspp_enable_builtin_pro_ad_hoc_server"])
    }

    @Test
    fun buildSessionCoreVariablesForIpv4HostSetsExactTwelveDecimalDigits() {
        val vars =
            PpssppAdhocDirectoryClient.buildSessionCoreVariablesForIp(
                adhocHost = "192.168.15.78",
                resolvedIpv4 = null,
                macAddress = "02:ab:cd:ef:12:34",
                enableBuiltinServer = false,
            )
        assertEquals("enabled", vars["ppsspp_enable_wlan"])
        assertEquals("IP address", vars["ppsspp_change_pro_ad_hoc_server_address"])

        val expectedDigits = listOf("1", "9", "2", "1", "6", "8", "0", "1", "5", "0", "7", "8")
        for (i in 1..12) {
            val key = "ppsspp_pro_ad_hoc_server_address%02d".format(i)
            assertEquals("Mismatch at $key", expectedDigits[i - 1], vars[key])
        }
    }

    @Test
    fun buildSessionCoreVariablesSetsMacAddressLowercaseHexNibblesAndBuiltinToggle() {
        val varsEnabled =
            PpssppAdhocDirectoryClient.buildSessionCoreVariablesForIp(
                adhocHost = "192.168.15.78",
                resolvedIpv4 = "192.168.15.78",
                macAddress = "02:AB:cd:EF:12:34",
                enableBuiltinServer = true,
            )
        assertEquals("enabled", varsEnabled["ppsspp_change_mac_address"])
        assertEquals("enabled", varsEnabled["ppsspp_enable_builtin_pro_ad_hoc_server"])

        val expectedNibbles = listOf("0", "2", "a", "b", "c", "d", "e", "f", "1", "2", "3", "4")
        for (i in 1..12) {
            val key = "ppsspp_change_mac_address%02d".format(i)
            assertEquals("Mismatch at $key", expectedNibbles[i - 1], varsEnabled[key])
        }

        val varsDisabled =
            PpssppAdhocDirectoryClient.buildSessionCoreVariablesForIp(
                adhocHost = "192.168.15.78",
                resolvedIpv4 = "192.168.15.78",
                macAddress = "02:ab:cd:ef:12:34",
                enableBuiltinServer = false,
            )
        assertEquals("disabled", varsDisabled["ppsspp_enable_builtin_pro_ad_hoc_server"])
    }

    @Test
    fun parseMgnStatusXmlHandlesReorderedAttributesMultipleGroupsAndEntities() {
        val xml =
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <status>
                <game usercount="5" name="Monster Hunter &amp; Friends">
                    <group usercount="3" name="Hall 1" />
                    <group name="Hall 2 &amp; Arena" usercount="2" />
                </game>
                <game usercount="1" name="OutRun 2006" />
            </status>
            """.trimIndent()

        val rooms = PpssppAdhocDirectoryClient.parseMgnStatusXml(xml)
        assertEquals(3, rooms.size)

        assertEquals("Monster Hunter & Friends", rooms[0].gameName)
        assertEquals("Hall 1", rooms[0].coreVersion)
        assertEquals("MGN (3 jog.) • Hall 1", rooms[0].hostName)
        assertEquals(MultiplayerProtocol.PPSSPP_ADHOC, rooms[0].protocol)
        assertEquals("psp", rooms[0].consoleId)

        assertEquals("Monster Hunter & Friends", rooms[1].gameName)
        assertEquals("Hall 2 & Arena", rooms[1].coreVersion)
        assertEquals("MGN (2 jog.) • Hall 2 & Arena", rooms[1].hostName)

        assertEquals("OutRun 2006", rooms[2].gameName)
        assertEquals("Madness Gaming (1 jog.)", rooms[2].hostName)
    }

    @Test
    fun fetchPresetRelayRoomForSprawlBrasilReturnsPpssppAdhocRoom() =
        runBlocking {
            val result = PpssppAdhocDirectoryClient.fetchPresetRelayRoom(MultiplayerServerPreset.PPSSPP_SPRAWL_BRASIL)
            assertTrue("Expected success result", result.isSuccess)
            val rooms = result.getOrThrow()
            assertEquals(1, rooms.size)
            val room = rooms.first()
            assertEquals(MultiplayerProtocol.PPSSPP_ADHOC, room.protocol)
            assertEquals("brazil-01.sprawl-relay.link", room.ip)
            assertEquals(27312, room.port)
            assertEquals("psp", room.consoleId)
        }
}
