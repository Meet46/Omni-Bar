package io.github.meet46.omnibar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PcBridgeRulesTest {

    @Test
    fun ipv4Validation() {
        listOf("192.168.1.23", "10.0.0.1", "255.255.255.255", "0.0.0.0", " 172.16.5.4 ").forEach {
            assertTrue(it, PcBridgeRules.isValidIp(it))
        }
        listOf("", "192.168.1", "192.168.1.256", "192.168.01.5", "1.2.3.4.5", "abc.def.ghi.jkl", "192.168.1.1:8765").forEach {
            assertFalse(it, PcBridgeRules.isValidIp(it))
        }
    }

    @Test
    fun portAndPinValidation() {
        assertEquals(8765, PcBridgeRules.parsePort("8765"))
        assertEquals(1, PcBridgeRules.parsePort("1"))
        assertEquals(65535, PcBridgeRules.parsePort("65535"))
        assertNull(PcBridgeRules.parsePort("0"))
        assertNull(PcBridgeRules.parsePort("65536"))
        assertNull(PcBridgeRules.parsePort("http"))
        assertTrue(PcBridgeRules.isValidPin("0421"))
        assertFalse(PcBridgeRules.isValidPin("421"))
        assertFalse(PcBridgeRules.isValidPin("42a1"))
    }

    @Test
    fun errorMessages() {
        val wrongPin = PcBridgeRules.failureForCode(401)
        assertEquals(BeamFailure.WrongPin, wrongPin.failure)
        assertEquals("Wrong PIN", wrongPin.message)
        assertEquals("PC error 500", PcBridgeRules.failureForCode(500).message)
        assertEquals("Could not reach PC at 192.168.1.5:8765", PcBridgeRules.unreachable("192.168.1.5", 8765))
        assertFalse(wrongPin.isSoftBeamFailure)
        assertTrue(BeamException(BeamFailure.NotSetUp, PcBridgeRules.NOT_SET_UP).isSoftBeamFailure)
    }

    @Test
    fun oldScriptAndRejectedRequests() {
        val old = PcBridgeRules.failureForCode(404, "not found")
        assertEquals(BeamFailure.OldScript, old.failure)
        assertEquals("Update the laptop script (Copy Script again)", old.message)
        assertTrue(old.isSoftBeamFailure)

        val rejected = PcBridgeRules.failureForCode(400, "Nothing to open")
        assertEquals(BeamFailure.Rejected, rejected.failure)
        assertEquals("Nothing to open", rejected.message)
        assertTrue(rejected.isSoftBeamFailure)
        assertEquals("Unknown command", PcBridgeRules.failureForCode(400, "unknown command").message)
        assertEquals("PC error 400", PcBridgeRules.failureForCode(400, null).message)

        assertEquals("Opened youtube.com", PcBridgeRules.commandMessage(" Opened youtube.com "))
        assertEquals("Done on laptop", PcBridgeRules.commandMessage(null))
    }

    @Test
    fun scriptVersionFromServerHeader() {
        assertEquals(2, PcBridgeRules.scriptVersion("OmniReceiver/2.0 Python/3.12.1"))
        assertEquals(1, PcBridgeRules.scriptVersion("OmniReceiver/1.0 Python/3.11.4"))
        assertEquals(0, PcBridgeRules.scriptVersion("BaseHTTP/0.6 Python/3.12.1"))
        assertEquals(0, PcBridgeRules.scriptVersion(null))
        assertTrue(LaptopInfo("LAPTOP", 2).supportsPull)
        assertFalse(LaptopInfo("LAPTOP", 1).supportsPull)
    }

    @Test
    fun laptopSetupCommand() {
        assertEquals("python omni_windows_receiver.py --install 4821 8765", PcBridgeRules.installLine("4821", 8765))
    }
}
