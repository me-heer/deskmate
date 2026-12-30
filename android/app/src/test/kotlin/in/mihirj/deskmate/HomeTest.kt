package `in`.mihirj.deskmate

import android.Manifest.permission.BLUETOOTH_CONNECT
import android.Manifest.permission.BLUETOOTH_SCAN
import android.Manifest.permission.POST_NOTIFICATIONS
import android.bluetooth.BluetoothAdapter
import android.content.ComponentName
import android.app.Activity
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.media.AudioAttributes
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowSystemVibrator
import org.robolectric.shadows.ShadowVibrator
import java.time.Duration

@Implements(className = "android.os.SystemVibrator", isInAndroidSdk = false)
class CountingVibrator : ShadowSystemVibrator() {
    companion object {
        var calls = 0
    }

    @Implementation
    public override fun vibrate(uid: Int, opPkg: String?, timings: LongArray?, repeat: Int, attributes: AudioAttributes?) {
        calls++
        super.vibrate(uid, opPkg, timings, repeat, attributes)
    }

    @Implementation
    public override fun vibrate(uid: Int, opPkg: String?, milliseconds: Long, attributes: AudioAttributes?) {
        calls++
        super.vibrate(uid, opPkg, milliseconds, attributes)
    }

    @Implementation
    public override fun vibrate(uid: Int, opPkg: String?, effect: VibrationEffect?, attributes: AudioAttributes?) {
        calls++
        super.vibrate(uid, opPkg, effect, attributes)
    }

    @Implementation
    public override fun vibrate(uid: Int, opPkg: String?, effect: VibrationEffect?, reason: String?, attributes: AudioAttributes?) {
        calls++
        super.vibrate(uid, opPkg, effect, reason, attributes)
    }

    @Implementation
    public override fun vibrate(uid: Int, opPkg: String?, effect: Any?, reason: String?, attributes: Any?) {
        calls++
        super.vibrate(uid, opPkg, effect, reason, attributes)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xhdpi", shadows = [CountingVibrator::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeTest {
    private val context = RuntimeEnvironment.getApplication()
    private val laptop = Laptop("02:00:00:00:00:02", "Mihir’s MacBook Pro")
    private var activity: Activity? = null
    private var controller: org.robolectric.android.controller.ActivityController<out android.app.Activity>? = null

    @Before fun setUp() {
        RuntimeEnvironment.setFontScale(1f)
        RuntimeEnvironment.setQualifiers("w411dp-h915dp-xhdpi")
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        Desk::class.java.getDeclaredField("prefs").apply { isAccessible = true }.set(null, null)
        context.getSharedPreferences("desk", 0).edit().clear().commit()
        context.getSharedPreferences("guard", 0).edit().clear().commit()
        Guard.running = false
        Desk.load(context)
        shadowOf(context.packageManager).installPackage(PackageInfo().apply {
            packageName = "com.example.app"
            applicationInfo = ApplicationInfo().apply {
                packageName = "com.example.app"
                nonLocalizedLabel = "Example"
                flags = ApplicationInfo.FLAG_INSTALLED
            }
        })
        shadowOf(context.packageManager).setApplicationIcon(
            "com.example.app",
            BitmapDrawable(context.resources, Bitmap.createBitmap(144, 144, Bitmap.Config.ARGB_8888)),
        )
        ShadowVibrator.reset()
        CountingVibrator.calls = 0
    }

    @After fun tearDown() {
        activity?.finish()
        controller?.pause()?.stop()?.destroy()
        controller = null
        activity = null
        wait(100)
    }

    private fun wait(ms: Int) {
        var t = 0
        while (t < ms) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
            if (t % 160 == 0) Thread.sleep(8)
            t += 16
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun roots(): List<View> {
        val global = Class.forName("android.view.WindowManagerGlobal")
        val instance = global.getMethod("getInstance").invoke(null)
        return global.getDeclaredField("mViews").apply { isAccessible = true }.get(instance) as List<View>
    }

    @Suppress("UNCHECKED_CAST")
    private fun clearWindows() {
        try {
            val global = Class.forName("android.view.WindowManagerGlobal")
            val instance = global.getMethod("getInstance").invoke(null)
            (global.getDeclaredField("mViews").apply { isAccessible = true }.get(instance) as MutableList<*>).clear()
        } catch (_: Throwable) {
        }
    }

    private fun views(v: View): List<View> =
        listOf(v) + ((v as? android.view.ViewGroup)?.let { group ->
            (0 until group.childCount).flatMap { views(group.getChildAt(it)) }
        } ?: emptyList())

    private fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap(::all)

    private fun nodes(): List<Pair<View, SemanticsNode>> =
        roots().filter { it.width > 0 }.flatMap(::views)
            .filter { it.javaClass.simpleName == "AndroidComposeView" }
            .flatMap { view ->
                val root = view as androidx.compose.ui.node.RootForTest
                all(root.semanticsOwner.unmergedRootSemanticsNode).map { view to it }
            }

    private fun texts(): List<String> = nodes().mapNotNull { (_, node) ->
        node.config.getOrElseNullable(SemanticsProperties.Text) { null }?.joinToString { it.text }
    }

    private fun find(text: String): Pair<View, SemanticsNode> = nodes().lastOrNull { (_, node) ->
        node.config.getOrElseNullable(SemanticsProperties.Text) { null }?.any { it.text == text } == true ||
            node.config.getOrElseNullable(SemanticsProperties.ContentDescription) { null }?.any { it == text } == true
    } ?: error("no '$text' in ${texts()}")

    private fun touch(view: View, action: Int, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        view.dispatchTouchEvent(MotionEvent.obtain(now, now, action, x, y, 0))
    }

    private fun tap(text: String) {
        val (view, node) = find(text)
        val center = node.boundsInRoot.center
        touch(view, MotionEvent.ACTION_DOWN, center.x, center.y)
        wait(60)
        touch(view, MotionEvent.ACTION_UP, center.x, center.y)
        wait(120)
    }

    private fun serviceOn() {
        shadowOf(context).grantPermissions(BLUETOOTH_SCAN, BLUETOOTH_CONNECT, POST_NOTIFICATIONS)
        shadowOf(BluetoothAdapter.getDefaultAdapter()).setEnabled(true)
        Guard.running = true
        val component = ComponentName(context, Guard::class.java)
        Settings.Secure.putInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        Settings.Secure.putString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            component.flattenToString(),
        )
    }

    private fun openMain() {
        val started = Robolectric.buildActivity(MainActivity::class.java).setup().visible()
        controller = started
        activity = started.get()
        wait(300)
    }

    private fun openCover(app: String) {
        val started = Robolectric.buildActivity(BlockedActivity::class.java, BlockedActivity.intent(context, app))
            .setup().visible()
        controller = started
        activity = started.get()
        wait(300)
    }

    private fun resetVibrator() {
        ShadowVibrator.reset()
        CountingVibrator.calls = 0
    }

    private fun vibrations() = CountingVibrator.calls

    private fun fieldLabel(text: String): Rect = nodes().mapNotNull { (_, node) ->
        val matches = node.config.getOrElseNullable(SemanticsProperties.Text) { null }
            ?.any { it.text == text } == true
        if (matches) node.boundsInRoot else null
    }.minByOrNull { it.top } ?: error("no label '$text' in ${texts()}")

    private fun checkHomeLabels(widthDp: Int, heightDp: Int, fontScale: Float) {
        RuntimeEnvironment.setQualifiers("w${widthDp}dp-h${heightDp}dp-xhdpi")
        RuntimeEnvironment.setFontScale(fontScale)
        serviceOn()
        Desk.link(listOf(laptop))
        Desk.setLocked(false)

        fun reopen(dbm: Int) {
            activity?.finish()
            controller?.pause()?.stop()?.destroy()
            controller = null
            activity = null
            clearWindows()
            Desk.hear(Ear.LISTENING, mapOf(laptop.address to dbm), emptySet())
            openMain()
        }

        fun assertGap(dbm: Int, density: Float, label: String) {
            val laptopBounds = fieldLabel("Laptop")
            val youBounds = fieldLabel("You")
            val gap = (youBounds.left - laptopBounds.right) / density
            assertTrue("$label at -$dbm on ${widthDp}dp scale $fontScale overlaps: gap $gap dp", gap > 0f)
            assertTrue("$label at -$dbm on ${widthDp}dp scale $fontScale has gap $gap dp", gap >= 9f)
            val screen = roots().first { it.width > 0 }.width
            assertTrue("$label at -$dbm stays on screen", youBounds.left >= 0f && youBounds.right <= screen + 0.5f)
        }

        reopen(-35)
        val density = context.resources.displayMetrics.density
        val root = roots().first { it.width > 0 }
        val w = root.width / density
        val h = root.height / density
        assertGap(-35, density, "You")
        val y35 = fieldLabel("You")
        val stopX = ((y35.left + y35.right) / 2f) / density
        val justInside = (-35 downTo -100).last { dbm -> youAt(fraction(dbm), w, h).x <= stopX + 1f }

        reopen(-39)
        assertGap(-39, density, "You")
        reopen(justInside)
        assertGap(justInside, density, "You")

        reopen(-65)
        assertGap(-65, density, "You")
        val y65 = fieldLabel("You")
        val old = youAt(fraction(-65), w, h).x
        val now = ((y65.left + y65.right) / 2f) / density
        assertEquals("farther signal keeps the old position", old, now, 0.5f)
    }
    @Test fun homeLabelsKeepGapAt411Scale1() = checkHomeLabels(411, 915, 1f)

    @Test fun homeLabelsKeepGapAt411Scale2() = checkHomeLabels(411, 915, 2f)

    @Test fun homeLabelsKeepGapAt320Scale1() = checkHomeLabels(320, 640, 1f)

    @Test fun homeLabelsKeepGapAt320Scale2() = checkHomeLabels(320, 640, 2f)

    @Test fun draggingTheRingSetsReachIncludingAnywhere() {
        shadowOf(context).grantPermissions(BLUETOOTH_SCAN, BLUETOOTH_CONNECT, POST_NOTIFICATIONS)
        val adapter = BluetoothAdapter.getDefaultAdapter()
        shadowOf(adapter).setEnabled(true)
        Guard.running = true
        val component = ComponentName(context, Guard::class.java)
        Settings.Secure.putInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        Settings.Secure.putString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            component.flattenToString(),
        )
        Desk.link(listOf(laptop))
        Desk.hear(Ear.LISTENING, mapOf(laptop.address to -54), emptySet())
        Desk.setLocked(true)
        openMain()
        tap("Reach")
        wait(200)

        val density = context.resources.displayMetrics.density
        val (view, ring) = find("How far it holds")
        val x = ring.boundsInRoot.center.x
        val poleY = activity!!.window.decorView.height * 0.33f
        fun drag(from: Float, to: Float, beforeLift: () -> Unit = {}) {
            touch(view, MotionEvent.ACTION_DOWN, x, poleY - from * density)
            wait(40)
            for (i in 1..20) {
                touch(view, MotionEvent.ACTION_MOVE, x, poleY - (from + (to - from) * i / 20f) * density)
                wait(32)
            }
            wait(40)
            beforeLift()
            touch(view, MotionEvent.ACTION_UP, x, poleY - to * density)
            wait(200)
        }

        drag(120f, 180f)
        assertTrue("dragging out widens the reach", Desk.state.value.edge!! < -75)
        drag(150f, 90f)
        assertTrue("dragging in shrinks the reach", Desk.state.value.edge!! in -70..-60)
        drag(100f, 260f) {
            assertTrue("the ring shows Anywhere before it is let go", texts().any { "Bluetooth loses you" in it })
            val (_, node) = find("How far it holds")
            assertEquals(
                "Anywhere",
                node.config.getOrElseNullable(SemanticsProperties.StateDescription) { null },
            )
        }
        assertNull("letting go at the end saves Anywhere", Desk.state.value.edge)
    }

    @Test fun lockedAfterPhaseShowsReadOnlyHomeAndAppsSheet() {
        serviceOn()
        Desk.link(listOf(laptop))
        Desk.state.value.blocked.toList().forEach { Desk.setBlocked(it, false) }
        Desk.setLocked(true)
        Desk.hear(Ear.LISTENING, mapOf(laptop.address to -54), emptySet())
        openMain()
        assertTrue(texts().contains("Step away from your desk to choose apps."))
        assertFalse(texts().contains("Choose apps"))
        tap("Apps")
        wait(300)
        assertTrue(texts().contains("Step away from your desk to change this list."))
        assertFalse(texts().any { "You can add apps now" in it })
    }

    @Test fun appsSheetShowsTheFirstDayWordsWhileLocked() {
        serviceOn()
        Desk.linkFromSetup(laptop)
        Desk.seenWelcome()
        Desk.setLocked(true)
        openMain()
        tap("Apps")
        wait(300)
        assertTrue(
            "texts=${texts()}",
            texts().contains(
                "For the first day, you can change this list at your desk. After that, only when you step away.",
            ),
        )
    }

    @Test fun roomMeasurementShowsControlsAndLeavingChangesNothing() {
        serviceOn()
        Desk.link(listOf(laptop))
        Desk.hear(Ear.LISTENING, mapOf(laptop.address to -54), emptySet())
        val before = Desk.state.value.edge
        openMain()
        tap("Reach")
        wait(200)
        assertTrue(texts().contains("Want your apps locked in the whole room? Walk around it once."))
        assertTrue(texts().contains("Measure my room"))
        tap("Measure my room")
        wait(200)
        Thread.sleep(1_250)
        wait(400)
        assertTrue(texts().contains("29 seconds left"))
        assertTrue(texts().contains("Walk along the walls and pause in the corners."))
        assertTrue(texts().contains("Measure my desk"))
        tap("Done")
        wait(400)
        assertEquals(before, Desk.state.value.edge)
        Thread.sleep(1_100)
        wait(300)
        assertEquals("leaving stops measuring and changes nothing", before, Desk.state.value.edge)

        tap("Reach")
        wait(200)
        tap("Measure my room")
        wait(5_000)
        assertTrue("the room measurement is running before stopping", texts().any { "seconds left" in it })
        controller!!.pause().stop()
        wait(200)
        repeat(28) {
            Desk.hear(Ear.LISTENING, mapOf(laptop.address to -75), emptySet())
            wait(1_000)
        }
        assertEquals("stopping the activity stops the room", before, Desk.state.value.edge)
        assertFalse(Desk.state.value.roomReach)
        controller!!.start().resume()
        wait(400)
        assertTrue(texts().contains("Sit where you work first, then tap."))
        assertFalse(texts().any { "seconds left" in it || it == "Walk along the walls and pause in the corners." })
    }

    @Test fun coverLockChangeVibratesOnlyWhileVisible() {
        val app = "com.instagram.android"
        Desk.setBlocked(app, true)
        Desk.setLocked(true)
        openCover(app)
        resetVibrator()
        Desk.setLocked(false)
        wait(250)
        assertEquals("unlocking on the cover vibrates once", 1, vibrations())

        resetVibrator()
        Desk.setLocked(true)
        wait(250)
        assertEquals("locking on the cover vibrates once", 1, vibrations())

        resetVibrator()
        controller!!.pause().stop()
        Desk.setLocked(false)
        controller!!.start().resume()
        wait(350)
        assertEquals("a cover stopped behind another app and resumed is silent", 0, vibrations())

        val power = context.getSystemService(PowerManager::class.java)
        shadowOf(power).setIsInteractive(false)
        resetVibrator()
        Desk.setLocked(true)
        wait(250)
        assertEquals("a lock change with the screen off is silent", 0, vibrations())
        shadowOf(power).setIsInteractive(true)
        wait(250)
        assertEquals("turning the screen on is silent", 0, vibrations())

        resetVibrator()
        controller!!.pause().stop()
        Desk.setLocked(false)
        wait(250)
        assertEquals("a stopped cover is silent for locking and unlocking", 0, vibrations())
        resetVibrator()
        controller!!.start().resume()
        wait(350)
        assertEquals("a resumed cover is silent after a hidden change", 0, vibrations())
    }

    @Test fun lockChangeOnHomeIsSilent() {
        serviceOn()
        Desk.link(listOf(laptop))
        Desk.hear(Ear.LISTENING, mapOf(laptop.address to -54), emptySet())
        Desk.setLocked(false)
        openMain()
        resetVibrator()
        Desk.setLocked(true)
        wait(250)
        assertEquals("Home does not vibrate when locking", 0, vibrations())

        resetVibrator()
        Desk.setLocked(false)
        wait(250)
        assertEquals("Home does not vibrate when unlocking", 0, vibrations())

        resetVibrator()
        controller!!.pause().stop()
        Desk.setLocked(true)
        wait(250)
        assertEquals("Home behind another app does not vibrate", 0, vibrations())
    }

    @Test fun guardBringingBackStoppedCoverVibratesOnce() {
        val app = "com.instagram.android"
        Desk.setBlocked(app, true)
        Desk.setLocked(true)
        openCover(app)
        resetVibrator()
        controller!!.pause().stop()
        Desk.setLocked(false)
        Desk.setLocked(true)
        controller!!.newIntent(BlockedActivity.intent(context, app))
        controller!!.restart().start().resume()
        wait(350)
        assertEquals("Guard bringing the cover back vibrates once", 1, vibrations())
    }

    @Test fun guardBringingBackStoppedCoverForAnotherBlockedAppVibratesOnce() {
        val app = "com.instagram.android"
        val other = "com.example.other"
        Desk.setBlocked(app, true)
        Desk.setBlocked(other, true)
        Desk.setLocked(true)
        openCover(app)
        resetVibrator()
        controller!!.pause().stop()
        Desk.setLocked(false)
        Desk.setLocked(true)
        controller!!.newIntent(BlockedActivity.intent(context, other))
        controller!!.restart().start().resume()
        wait(350)
        assertEquals("a different blocked app still vibrates once", 1, vibrations())
    }

    @Test fun newIntentsToVisibleCoverStaySilent() {
        val app = "com.instagram.android"
        Desk.setBlocked(app, true)
        Desk.setLocked(true)
        openCover(app)
        resetVibrator()
        controller!!.newIntent(BlockedActivity.intent(context, app))
        wait(250)
        controller!!.newIntent(BlockedActivity.intent(context, app))
        wait(250)
        assertEquals("new intents to a visible cover do not vibrate", 0, vibrations())
    }

    @Test fun regionsKeepsTheNewRectangleWhenTheOldOwnerIsRemoved() {
        val regions = Regions()
        val first = Any()
        val second = Any()
        regions.put("words", first, Rect(10f, 20f, 30f, 40f))
        regions.put("words", second, Rect(50f, 60f, 70f, 80f))
        regions.remove("words", first)
        assertArrayEquals(floatArrayOf(50f, 60f, 70f, 80f), regions.rects, 0f)
        regions.remove("words", second)
        assertEquals(0, regions.rects.size)

        regions.band("bottom", first, 120f)
        regions.band("bottom", second, 240f)
        regions.remove("bottom", first)
        assertArrayEquals(floatArrayOf(-1000f, 240f, 3000f, 3000f), regions.rects, 0f)
        regions.remove("bottom", second)
        assertEquals(0, regions.rects.size)
    }

    @Test fun homeShowsNoSignalWhenPairedLaptopAnswersWithoutItsSignal() {
        serviceOn()
        Desk.link(listOf(laptop))
        Desk.setBlocked("com.example.app", true)
        Desk.setLocked(false)
        Desk.hear(Ear.LISTENING, emptyMap(), emptySet(), notHeard = true, stopped = laptop.address)
        openMain()
        assertTrue("texts=${texts()}", texts().contains("No signal"))
        assertTrue(
            "texts=${texts()}",
            texts().contains(
                "Deskmate isn’t answering on MacBook Pro, so nothing locks. Wake the laptop or open Deskmate on it.",
            ),
        )
        assertFalse("the laptop name is replaced by No signal", texts().contains("MacBook Pro"))
    }

    @Test fun homeShowsNotHeardWhenNoLaptopSignalIsKnown() {
        serviceOn()
        Desk.link(listOf(laptop))
        Desk.setBlocked("com.example.app", true)
        Desk.setLocked(false)
        Desk.hear(Ear.LISTENING, emptyMap(), emptySet(), notHeard = true)
        openMain()
        assertTrue("texts=${texts()}", texts().contains("Away"))
        assertTrue(
            "texts=${texts()}",
            texts().contains(
                "Your apps are open. Your phone can’t hear your laptop. At your desk? Open Deskmate on it.",
            ),
        )
        assertTrue("both new cases show No signal in the Laptop row", texts().contains("No signal"))
        assertFalse(texts().contains("Deskmate isn’t answering on MacBook Pro, so nothing locks. Wake the laptop or open Deskmate on it."))
    }

    @Test fun noAppsKeepsAwayAndChooseAppsWhenStopped() {
        serviceOn()
        Desk.link(listOf(laptop))
        Desk.state.value.blocked.toList().forEach { Desk.setBlocked(it, false) }
        Desk.setLocked(false)
        Desk.hear(Ear.LISTENING, emptyMap(), emptySet(), notHeard = true, stopped = laptop.address)
        openMain()
        assertTrue("texts=${texts()}", texts().contains("Away"))
        assertTrue(texts().contains("Choose the apps that pull you away from your work."))
        assertTrue(texts().contains("Choose apps"))
        assertFalse(texts().contains("Deskmate isn’t answering on MacBook Pro, so nothing locks. Wake the laptop or open Deskmate on it."))
    }
}
