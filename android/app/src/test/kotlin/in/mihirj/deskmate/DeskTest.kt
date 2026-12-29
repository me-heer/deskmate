package `in`.mihirj.deskmate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DeskTest {
    private val context = RuntimeEnvironment.getApplication()
    private val laptop = Laptop("02:00:00:00:00:02", "Mihir’s MacBook Pro")

    @Before fun fresh() {
        Desk::class.java.getDeclaredField("prefs").apply { isAccessible = true }.set(null, null)
        context.getSharedPreferences("desk", 0).edit().clear().commit()
        Desk.load(context)
    }

    @Test fun lockedListIsEditableForTheFirstDayOnly() {
        Desk.linkFromSetup(laptop)
        val start = Desk.state.value.phaseStart!!
        Desk.setLocked(true)
        val almost = start + 23 * 60 * 60 * 1000L + 59 * 60 * 1000L
        val over = start + Desk.PHASE_MS
        assertTrue(Desk.state.value.inTrial(almost))
        Desk.setBlocked("com.example.added", true, almost)
        assertTrue("can add during the phase", "com.example.added" in Desk.state.value.blocked)
        Desk.setBlocked("com.instagram.android", false, almost)
        assertFalse("can remove during the phase", "com.instagram.android" in Desk.state.value.blocked)

        assertFalse(Desk.state.value.inTrial(over))
        Desk.setBlocked("com.example.late", true, over)
        assertFalse("cannot add after the phase", "com.example.late" in Desk.state.value.blocked)
        Desk.setBlocked("com.facebook.katana", false, over)
        assertTrue("cannot remove after the phase", "com.facebook.katana" in Desk.state.value.blocked)
    }

    @Test fun clockEarlierThanTheStartEndsThePhase() {
        Desk.linkFromSetup(laptop)
        val start = Desk.state.value.phaseStart!!
        Desk.setLocked(true)
        val back = start - 1
        assertFalse(Desk.state.value.inTrial(back))
        Desk.setBlocked("com.example.back", true, back)
        assertFalse("a clock set back ends the phase", "com.example.back" in Desk.state.value.blocked)
    }

    @Test fun phaseStartsOnceAndAnUpdatedInstallHasNone() {
        Desk.linkFromSetup(laptop)
        val start = Desk.state.value.phaseStart!!
        Desk.unlink(laptop)
        Desk.linkFromSetup(laptop)
        assertEquals("the phase start is saved once", start, Desk.state.value.phaseStart)

        Desk::class.java.getDeclaredField("prefs").apply { isAccessible = true }.set(null, null)
        context.getSharedPreferences("desk", 0).edit().clear()
            .putStringSet("laptops", setOf("${laptop.address} ${laptop.name}"))
            .putBoolean("locked", true)
            .commit()
        Desk.load(context)
        val now = System.currentTimeMillis()
        assertFalse("an updated install has no phase", Desk.state.value.inTrial(now))
        Desk.setBlocked("com.example.updated", true, now)
        assertFalse("com.example.updated" in Desk.state.value.blocked)
        Desk.setLocked(false)
        Desk.unlink(laptop)
        Desk.linkFromSetup(laptop)
        assertFalse("an updated install does not start a phase later", Desk.state.value.inTrial(now))
    }

    @Test fun roomWalkUsesTheWeakCornerAndNeedsEnoughReadings() {
        val initial = Desk.state.value.edge
        assertFalse(Desk.setRoomEdge(List(14) { -86 }))
        assertEquals("too few readings change nothing", initial, Desk.state.value.edge)
        assertFalse(Desk.state.value.roomReach)

        val walk = List(24) { -54 } + List(6) { -86 }
        assertTrue(Desk.setRoomEdge(walk))
        assertEquals(-86, Desk.state.value.edge)
        assertTrue(Desk.state.value.roomReach)
        assertEquals("In the room", reachName(Desk.state.value.edge, Desk.state.value.roomReach))

        assertTrue(Desk.setRoomEdge(List(15) { -95 }))
        assertEquals(-90, Desk.state.value.edge)
        assertTrue(Desk.setRoomEdge(List(15) { -40 }))
        assertEquals(-51, Desk.state.value.edge)

        assertTrue(Desk.setRoomEdge(List(30) { -55 }))
        assertEquals(-61, Desk.state.value.edge)
        assertEquals(
            "a room reach stays In the room at a stronger edge",
            "In the room",
            reachName(Desk.state.value.edge, Desk.state.value.roomReach),
        )
        Desk.setEdge(-55)
        assertFalse("dragging clears the room reach", Desk.state.value.roomReach)
        assertEquals("At the desk", reachName(Desk.state.value.edge, Desk.state.value.roomReach))

        assertTrue(Desk.setRoomEdge(walk))
        Desk.setDesk(-55)
        assertFalse("measuring the desk clears the room reach", Desk.state.value.roomReach)
    }
}
