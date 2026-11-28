package io.github.meet46.omnibar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LaptopFinderRulesTest {

    @Test
    fun iphoneHotspotIsFourteenAddresses() {
        // An iPhone hotspot is a /28: 172.20.10.1 – .14, the phone at .2 skipped.
        val hosts = LaptopFinderRules.hosts("172.20.10.2", 28)
        assertEquals(13, hosts.size)
        assertFalse("172.20.10.2" in hosts)
        assertTrue("172.20.10.3" in hosts)
        assertTrue("172.20.10.1" in hosts)
        assertFalse("172.20.10.0" in hosts)   // network address
        assertFalse("172.20.10.15" in hosts)  // broadcast
        // Nearest first: the laptop is usually a neighbour.
        assertEquals(listOf("172.20.10.1", "172.20.10.3"), hosts.take(2).sorted())
    }

    @Test
    fun homeWifiIsA24() {
        val hosts = LaptopFinderRules.hosts("192.168.1.105", 24)
        assertEquals(253, hosts.size)
        assertTrue("192.168.1.106" in hosts)
        assertEquals(setOf("192.168.1.104", "192.168.1.106"), hosts.take(2).toSet())
    }

    @Test
    fun bigNetworksAreNarrowedToThePhones24() {
        val hosts = LaptopFinderRules.hosts("10.5.7.20", 16)
        assertEquals(253, hosts.size)
        assertTrue(hosts.all { it.startsWith("10.5.7.") })
    }

    @Test
    fun nothingToScanForOddAddresses() {
        assertTrue(LaptopFinderRules.hosts("not an ip", 24).isEmpty())
        assertTrue(LaptopFinderRules.hosts("192.168.0.300", 24).isEmpty())
        assertTrue(LaptopFinderRules.hosts("192.168.0.5", 32).isEmpty())
        assertTrue(LaptopFinderRules.hosts("192.168.0.5", 0).isEmpty())
    }

    @Test
    fun onlyOmniReceiversGetThePin() {
        assertTrue(LaptopFinderRules.isReceiver("OmniReceiver/5.0 Python/3.15.2"))
        assertFalse(LaptopFinderRules.isReceiver("nginx/1.25"))
        assertFalse(LaptopFinderRules.isReceiver(null))
    }

    @Test
    fun theKnownLaptopWinsElseTheFirst() {
        val a = FoundLaptop("172.20.10.3", "MyLaptop")
        val b = FoundLaptop("172.20.10.5", "Other")
        assertEquals(a, LaptopFinderRules.pick(listOf(b, a), "mylaptop"))
        assertEquals(b, LaptopFinderRules.pick(listOf(b, a), null))
        assertNull(LaptopFinderRules.pick(emptyList(), "MyLaptop"))
    }

    private val reply = """{"omni": 5, "host": "MyLaptop", "port": 8765, "ipv4": ["172.20.10.3", "192.168.85.1"],
        "ipv6": ["2001:db8:42:4172:9049:c64b:e14c:2f83", "2001:db8:42:4172:6928:ed97:43be:8844"]}"""

    @Test
    fun discoveryAnswers() {
        val parsed = LaptopFinderRules.parseReply(reply, 8765)!!
        assertEquals("MyLaptop", parsed.host)
        assertEquals(2, parsed.ipv6.size)
        // Another receiver port, or not an answer at all.
        assertNull(LaptopFinderRules.parseReply(reply, 8766))
        assertNull(LaptopFinderRules.parseReply("hello", 8765))
        assertNull(LaptopFinderRules.parseReply("""{"port": 8765}""", 8765))
    }

    @Test
    fun anIpv6OnlyPhoneOnAnIphoneHotspot() {
        // The phone has only IPv6 (2001:db8:42:4172::/64) and Android's 192.0.0.4 translator.
        val parsed = LaptopFinderRules.parseReply(reply, 8765)!!
        val candidates = LaptopFinderRules.candidates(parsed, listOf("2001:db8:42:4172"), null, 0, "fe80::824:18fd:304a:a569")
        assertEquals(listOf("2001:db8:42:4172:9049:c64b:e14c:2f83", "2001:db8:42:4172:6928:ed97:43be:8844"), candidates)
    }

    @Test
    fun anIpv4PhoneAtHome() {
        val home = """{"omni": 5, "host": "MyLaptop", "port": 8765, "ipv4": ["192.168.1.106"], "ipv6": []}"""
        val parsed = LaptopFinderRules.parseReply(home, 8765)!!
        assertEquals(listOf("192.168.1.106"), LaptopFinderRules.candidates(parsed, emptyList(), "192.168.1.105", 24, "192.168.1.106"))
        // Laptop addresses on other networks (VPN, virtual adapters) aren't tried.
        val parsed2 = LaptopFinderRules.parseReply(reply, 8765)!!
        assertEquals(listOf("172.20.10.3"), LaptopFinderRules.candidates(parsed2, emptyList(), "172.20.10.2", 28, null))
    }

    @Test
    fun ownHotspotPrefersIpv4() {
        val reply = """{"omni": 5, "host": "MyLaptop", "port": 8765, "ipv4": ["10.42.0.86", "192.168.85.1"], "ipv6": ["2001:db8:4635:8074:8dd9:24da:e032:3483"]}"""
        val parsed = LaptopFinderRules.parseReply(reply, 8765)!!
        val candidates = LaptopFinderRules.candidates(parsed, listOf("2001:db8:4635:8074"), "10.42.0.94", 24, "10.42.0.86")
        assertEquals(listOf("10.42.0.86", "2001:db8:4635:8074:8dd9:24da:e032:3483"), candidates)
    }

    @Test
    fun ipv6Helpers() {
        assertEquals("2001:db8:42:4172", LaptopFinderRules.ipv6Prefix64("2001:db8:42:4172:6928:ed97:43be:8844"))
        assertEquals("2001:db8:42:4172", LaptopFinderRules.ipv6Prefix64("2001:db8:0042:4172::1%wlan0"))
        assertNull(LaptopFinderRules.ipv6Prefix64("172.20.10.3"))
        assertTrue(LaptopFinderRules.sameIpv4Subnet("172.20.10.3", "172.20.10.2", 28))
        assertFalse(LaptopFinderRules.sameIpv4Subnet("192.168.85.1", "172.20.10.2", 28))
        assertTrue(PcBridgeRules.isValidIp("2001:db8:42:4172:6928:ed97:43be:8844"))
        assertTrue(PcBridgeRules.isValidIp("172.20.10.3"))
        assertFalse(PcBridgeRules.isValidIp("192.168.1.1:8765"))
        assertFalse(PcBridgeRules.isValidIp("2409:zz::1"))
        assertEquals("[2001:db8::1]", PcBridgeRules.urlHost("2001:db8::1"))
        assertEquals("172.20.10.3", PcBridgeRules.urlHost(" 172.20.10.3 "))
    }

    @Test
    fun whichInterfacesCanBeThePhonesHotspot() {
        // MediaTek / Qualcomm / Samsung hotspot names, USB tethering.
        listOf("ap0", "wlan1", "swlan0", "softap0", "rndis0", "ncm0").forEach {
            assertTrue(it, PhoneHotspot.isHotspotCandidate(it, activeIface = "ccmni2"))
        }
        // Mobile data, translators, tunnels, Wi-Fi Direct, loopback.
        listOf("ccmni2", "rmnet_data0", "v4-wlan0", "tun0", "p2p0", "lo", "dummy0", "ip6tnl0").forEach {
            assertFalse(it, PhoneHotspot.isHotspotCandidate(it, activeIface = "ccmni2"))
        }
        // The Wi-Fi the phone itself is connected to isn't its hotspot.
        assertFalse(PhoneHotspot.isHotspotCandidate("wlan0", activeIface = "wlan0"))
    }
}
