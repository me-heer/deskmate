package `in`.mihirj.deskmate

import org.junit.Assert.assertEquals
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
        tried(address, reached, now)
        return run(1, null)
    }

    /** One reading and update after [ms], optionally while walking and scanning fast. */
    private fun Proximity.hold(
        ms: Long,
        dbm: Int?,
        moving: Boolean = false,
        lowLatency: Boolean = false,
        address: String = "air",
    ): Boolean {
        now += ms
        if (dbm != null) heard(address, dbm, now)
        return update(linked, now, moving, lowLatency)
    }

    private fun lockTime(moving: Boolean): Long {
        now = 1_000_000L
        val phone = measuring(edge = -66, locked = false)
        repeat(60) { phone.hold(250, -88, moving, moving) }
        val start = now
        repeat(80) {
            phone.hold(250, -54, moving, moving)
            if (phone.locked) return now - start
        }
        return -1
    }

    private fun unlockTime(moving: Boolean): Long {
        now = 1_000_000L
        val phone = measuring(edge = -66, locked = true)
        repeat(60) { phone.hold(250, -54, moving, moving) }
        val start = now
        repeat(80) {
            phone.hold(250, -88, moving, moving)
            if (!phone.locked) return now - start
        }
        return -1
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
        assertFalse("reachable from the next room", measuring().run { tried("air", true, now); run(60, -85) })
        val anywhere = measuring(edge = null)
        assertTrue(anywhere.attempt(true))
        assertTrue("silence alone is not out of range", anywhere.run(120, null))
    }

    @Test fun anyOneOfSeveralLaptopsKeepsItLocked() {
        val phone = connecting()
        val both = setOf("air", "pro")
        fun answers(air: Boolean, pro: Boolean): Boolean {
            phone.tried("air", air, now)
            phone.tried("pro", pro, now)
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

    @Test fun flickerCaseLocksOnceAndStaysLocked() {
        now = 1_000_000L
        val phone = measuring(edge = -66, locked = false)
        repeat(30) { phone.hold(1_000, -88) }
        val start = now
        val changes = ArrayList<Pair<Long, Boolean>>()
        var last = phone.locked
        repeat(10) {
            phone.hold(1_000, -54)
            if (phone.locked != last) {
                last = phone.locked
                changes.add(now - start to last)
            }
        }
        assertEquals(listOf(3_000L to true), changes)
        assertTrue(phone.locked)
    }

    @Test fun movingJumpsAreFastAndStillJumpsKeepTodaysTiming() {
        val movingLock = lockTime(moving = true)
        val movingUnlock = unlockTime(moving = true)
        val stillLock = lockTime(moving = false)
        val stillUnlock = unlockTime(moving = false)
        assertTrue("moving lock took ${movingLock}ms", movingLock in 1..2_000)
        assertTrue("moving unlock took ${movingUnlock}ms", movingUnlock in 1..3_500)
        assertEquals(2_750L, stillLock)
        assertEquals(4_750L, stillUnlock)
    }

    @Test fun movingOneSecondDipDoesNotUnlock() {
        now = 1_000_000L
        val phone = measuring(edge = -66, locked = true)
        repeat(60) { phone.hold(250, -54, moving = true, lowLatency = true) }
        repeat(4) {
            assertTrue(phone.locked)
            assertTrue(phone.hold(250, -74, moving = true, lowLatency = true))
        }
        repeat(20) { assertTrue(phone.hold(250, -54, moving = true, lowLatency = true)) }
    }

    @Test fun movingUnlockDoesNotWaitForLeaveWindowAfterListeningStarts() {
        now = 1_000_000L
        val phone = measuring(edge = -66, locked = true)
        repeat(8) { phone.hold(250, -54, moving = true, lowLatency = true) }
        val start = now
        var delay = -1L
        repeat(20) {
            phone.hold(250, -88, moving = true, lowLatency = true)
            if (delay < 0 && !phone.locked) delay = now - start
        }
        assertTrue("fast unlock waited ${delay}ms", delay in 1..3_500)
    }

    @Test fun recentSignalUsesThreeSecondsAndTheReadingMinimum() {
        val base = 1_000_000L
        val fast = Proximity(false).apply { listen(base) }
        repeat(7) { fast.heard("air", -54, base + (it + 1) * 250L) }
        fast.heard("air", -80, base + 2_000L)
        assertEquals(mapOf("air" to -54), fast.recent(base + 2_000L))
        fast.heard("air", -50, base + 4_000L)
        fast.heard("air", -50, base + 4_250L)
        assertEquals(
            "a frequent sender needs at least three readings in the 3 s window",
            emptyMap<String, Int>(),
            fast.recent(base + 5_100L),
        )

        val slow = Proximity(false).apply { listen(base) }
        slow.heard("air", -60, base + 1_000L)
        assertEquals(mapOf("air" to -60), slow.recent(base + 2_500L))

        val steady = Proximity(false).apply { listen(base) }
        steady.heard("air", -90, base)
        steady.heard("air", -55, base + 500L)
        steady.heard("air", -55, base + 750L)
        steady.heard("air", -55, base + 1_000L)
        assertEquals(mapOf("air" to -55), steady.recent(base + 3_500L))
    }

    @Test fun stoppedEvidenceExpiresAfterThirtySecondsAndClearsWhenHeard() {
        val phone = measuring(edge = -66).apply { paired = linked }
        assertFalse(phone.stopped("air", now))
        phone.tried("air", true, now)
        assertTrue(phone.stopped("air", now))
        assertTrue(phone.stopped("air", now + 29_999))
        assertTrue(phone.stopped("air", now + 30_000))
        assertFalse(phone.stopped("air", now + 30_001))

        phone.tried("air", true, now)
        phone.heard("air", -70, now + 1_000)
        assertFalse("hearing the laptop clears its stop evidence", phone.stopped("air", now + 2_000))
        assertFalse("and it stays gone after silence", phone.stopped("air", now + 3_000))
    }

    @Test fun reachingAMeasuredLaptopDoesNotChangeLockOrUnlockDecisions() {
        now = 1_000_000L
        val reached = measuring(edge = -66)
        val plain = measuring(edge = -66)
        fun step(ms: Long, dbm: Int?, answer: Boolean = false) {
            now += ms
            if (dbm != null) {
                reached.heard("air", dbm, now)
                plain.heard("air", dbm, now)
            }
            if (answer) reached.tried("air", true, now)
            val a = reached.update(linked, now)
            val b = plain.update(linked, now)
            assertEquals("the classic answer must not move a lock decision", b, a)
        }
        repeat(20) { step(250, -88) }
        step(0, null, answer = true)
        assertTrue("the answered laptop is known to be stopped", reached.stopped("air", now))
        assertFalse("but classic reach alone does not lock a measured laptop", reached.locked)
        repeat(24) { step(250, -54) }
        assertTrue("a strong Deskmate signal still locks both", reached.locked && plain.locked)
        repeat(24) { step(250, -88) }
        assertFalse("a weak signal still unlocks both", reached.locked || plain.locked)
    }

    @Test fun reachingAMeasuredLaptopWithAnywhereLocksButIsNotStopped() {
        val phone = measuring(edge = null).apply { paired = linked }
        phone.tried("air", true, now)
        assertFalse("Anywhere uses the connection answer, so the app is not stopped", phone.stopped("air", now))
        assertTrue(phone.update(linked, now))
    }
}
