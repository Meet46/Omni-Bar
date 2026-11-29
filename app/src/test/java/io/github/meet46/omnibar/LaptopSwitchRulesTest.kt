package io.github.meet46.omnibar

import org.junit.Assert.assertEquals
import org.junit.Test

/** The Laptop widget's states and wording. */
class LaptopSwitchRulesTest {

    @Test
    fun answersBecomeStates() {
        assertEquals(LaptopLock.LOCKED, LaptopSwitchRules.fromAnswer(Result.success(true)))
        assertEquals(LaptopLock.UNLOCKED, LaptopSwitchRules.fromAnswer(Result.success(false)))
        fun failed(failure: BeamFailure) = LaptopSwitchRules.fromAnswer(Result.failure(BeamException(failure, "x")))
        assertEquals(LaptopLock.ASLEEP, failed(BeamFailure.Unreachable))
        assertEquals(LaptopLock.AWAY, failed(BeamFailure.NoNetwork))
        assertEquals(LaptopLock.NOT_SET_UP, failed(BeamFailure.NotSetUp))
        assertEquals(LaptopLock.UNKNOWN, failed(BeamFailure.WrongPin))
        assertEquals(LaptopLock.UNKNOWN, LaptopSwitchRules.fromAnswer(Result.failure(IllegalStateException())))
    }

    @Test
    fun eachStateSaysWhatATapDoes() {
        assertEquals("Tap to unlock", LaptopSwitchRules.action(LaptopLock.LOCKED))
        assertEquals("Tap to lock", LaptopSwitchRules.action(LaptopLock.UNLOCKED))
        assertEquals("UNLOCK", LaptopSwitchRules.verb(LaptopLock.LOCKED))
        assertEquals("LOCK", LaptopSwitchRules.verb(LaptopLock.UNLOCKED))
        LaptopLock.entries.forEach {
            assert(LaptopSwitchRules.status(it).isNotBlank())
            assert(LaptopSwitchRules.action(it).isNotBlank())
        }
    }

    @Test
    fun savedStateSurvivesAndJunkIsUnknown() {
        LaptopLock.entries.forEach { assertEquals(it, LaptopSwitchRules.parse(it.name)) }
        assertEquals(LaptopLock.UNKNOWN, LaptopSwitchRules.parse(null))
        assertEquals(LaptopLock.UNKNOWN, LaptopSwitchRules.parse("OPEN"))
    }
}
