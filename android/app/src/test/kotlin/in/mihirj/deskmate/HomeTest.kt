package `in`.mihirj.deskmate

import android.Manifest.permission.BLUETOOTH_CONNECT
import android.Manifest.permission.BLUETOOTH_SCAN
import android.Manifest.permission.POST_NOTIFICATIONS
import android.bluetooth.BluetoothAdapter
import android.content.ComponentName
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import org.junit.After
import org.junit.Assert.assertEquals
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
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeTest {
    private val context = RuntimeEnvironment.getApplication()
    private val laptop = Laptop("02:00:00:00:00:02", "Mihir’s MacBook Pro")
    private var activity: MainActivity? = null

    @Before fun setUp() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        Desk::class.java.getDeclaredField("prefs").apply { isAccessible = true }.set(null, null)
        context.getSharedPreferences("desk", 0).edit().clear().commit()
        context.getSharedPreferences("guard", 0).edit().clear().commit()
        Guard.running = false
        Desk.load(context)
    }

    @After fun tearDown() {
        activity?.finish()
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
        activity = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get()
        wait(300)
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
}
