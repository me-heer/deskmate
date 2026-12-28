package `in`.mihirj.deskmate

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProximityTest {
    private val linked = setOf("air")
    private var now = 1_000_000L

    /** Runs [seconds] of one update a second, hearing the laptop at [dbm] each time unless it is null. */
    private fun Proximity.run(seconds: Int, dbm: Int?, address: String = "air"): Boolean {
        repeat(seconds) {
            now += 1_000
            if (dbm != null) heard(address, dbm, now)
            update(linked, now)
        }
        return locked
    }

    /** One connection attempt, then one update. */
    private fun Proximity.attempt(reached: Boolean, address: String = "air"): Boolean {
        tried(address, reached)
        return run(1, null)
    }

    /** A phone that can read the laptop's signal strength. */
    private fun measuring(edge: Int? = -66, locked: Boolean = false) =
        Proximity(locked).apply { enterDbm = edge; measured = linked; listen(now) }

    /** A phone that can only try to connect. */
    private fun connecting(locked: Boolean = false) = Proximity(locked).apply { enterDbm = -66; listen(now) }

    @Test fun locksNearAndUnlocksOnceGone() {
        val phone = measuring()
        assertTrue(phone.run(5, -50))
        assertTrue("a short dropout is not leaving", phone.run(12, null))
        assertFalse(phone.run(5, null))
    }

    @Test fun ignoresAWeakOrUnlinkedLaptop() {
        assertFalse(measuring().run(60, -72))
        assertTrue("the same signal is inside a wider reach", measuring(edge = -78).run(60, -72))
        assertFalse(measuring().run(60, -40, address = "other"))
        assertFalse(connecting().attempt(true, address = "other"))
    }

    @Test fun holdsBetweenTheTwoEdges() {
        assertFalse(measuring(locked = false).run(60, -69))
        assertTrue(measuring(locked = true).run(60, -69))
        assertFalse(measuring(locked = true).run(60, -75))
    }

    @Test fun strayReadingsDoNotDecide() {
        val atDesk = measuring(locked = true)
        repeat(10) { assertTrue(atDesk.run(1, -95) && atDesk.run(4, -55)) }

        val left = measuring(locked = true)
        repeat(3) { left.run(1, -62); left.run(4, -80) }
        assertFalse("a spike now and then must not keep it locked", left.locked)
    }

    @Test fun shrinkingTheReachOpensAppsThatAreOutsideIt() {
        val phone = measuring(edge = -78)
        assertTrue(phone.run(20, -75))
        phone.enterDbm = -66
        assertFalse(phone.run(2, -75))
    }

    @Test fun connectingIsEnoughWhenThereIsNoSignalToRead() {
        val phone = connecting()
        assertFalse(phone.attempt(false))
        assertTrue(phone.attempt(true))
        assertTrue("one failed attempt can be bad luck", phone.attempt(false))
        assertTrue("and a good one clears it", phone.attempt(true))
        assertTrue(phone.attempt(false))
        assertFalse(phone.attempt(false))
    }

    @Test fun signalStrengthOutranksConnecting() {
        assertFalse("reachable from the next room", measuring().run { tried("air", true); run(60, -85) })
        val anywhere = measuring(edge = null)
        assertTrue(anywhere.attempt(true))
        assertTrue("silence alone is not out of range", anywhere.run(120, null))
    }

    @Test fun anyOneOfSeveralLaptopsKeepsItLocked() {
        val phone = connecting()
        val both = setOf("air", "pro")
        fun answers(air: Boolean, pro: Boolean): Boolean {
            phone.tried("air", air)
            phone.tried("pro", pro)
            now += 1_000
            return phone.update(both, now)
        }
        assertTrue(answers(air = false, pro = true))
        repeat(5) { assertTrue(answers(air = false, pro = true)) }
        assertTrue(answers(air = false, pro = false))
        assertFalse(answers(air = false, pro = false))
    }

    @Test fun locksAndUnlocksAnUnpairedLaptop() {
        val phone = measuring(edge = -66).apply { paired = emptySet() }
        assertFalse(phone.needsTry("air"))
        assertTrue(phone.run(5, -50))
        assertTrue("a short dropout is not leaving", phone.run(12, null))
        assertFalse(phone.run(5, null))
    }

    @Test fun unpairedLaptopWithAnywhereUsesSignalOnly() {
        val phone = Proximity(locked = false).apply {
            enterDbm = null
            measured = linked
            paired = emptySet()
            listen(now)
        }
        assertFalse(phone.needsTry("air"))
        assertTrue(phone.run(3, -70))
        assertTrue("hearing it keeps it locked", phone.run(10, null))
        assertFalse("silence beyond the window is proof it left", phone.run(6, null))
    }

    @Test fun bluetoothOffIsNotLeaving() {
        val phone = connecting(locked = true)
        phone.listen(null)
        repeat(5) { assertTrue(phone.attempt(false)) }
        phone.listen(now)
        assertTrue("it has to fail twice while Bluetooth is on", phone.attempt(false))
        assertFalse(phone.attempt(false))
    }
}
