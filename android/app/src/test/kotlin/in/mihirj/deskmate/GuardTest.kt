package `in`.mihirj.deskmate

import android.Manifest.permission.BLUETOOTH_CONNECT
import android.Manifest.permission.BLUETOOTH_SCAN
import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.Notification
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.le.ScanRecord
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GuardTest {
    /** The bytes a Mac puts on the air: flags, then one 128-bit service UUID, least significant byte first. */
    private fun advertisement(uuid: String): ScanRecord {
        val bytes = uuid.replace("-", "").chunked(2).map { it.toInt(16).toByte() }.reversed()
        val packet = byteArrayOf(2, 1, 6, 17, 7) + bytes + ByteArray(40)
        return ScanRecord::class.java.getMethod("parseFromBytes", ByteArray::class.java).invoke(null, packet) as ScanRecord
    }

    private fun matches(record: ScanRecord) = Beacon.filter.matches(
        @Suppress("DEPRECATION")
        ScanResult(BluetoothAdapter.getDefaultAdapter().getRemoteDevice("02:00:00:00:00:01"), record, -50, 0),
    )

    @Test fun readsThePairedAddressAMacBroadcasts() {
        val air = advertisement("DE5C3A7E-6B1D-4F0A-9C27-A4830E7F3A2C")
        assertTrue(matches(air))
        assertEquals("A4:83:0E:7F:3A:2C", Beacon.addressIn(air))

        val other = advertisement("DE5C3A7E-6B1D-4F0A-9C28-A4830E7F3A2C")
        assertFalse(matches(other))
        assertNull(Beacon.addressIn(other))
    }

    @Before fun reset() {
        fresh(RuntimeEnvironment.getApplication())
    }

    private fun connect(guard: Guard) {
        Guard::class.java.getDeclaredMethod("onServiceConnected").apply { isAccessible = true }.invoke(guard)
    }

    private fun fresh(context: Context) {
        Desk::class.java.getDeclaredField("prefs").apply { isAccessible = true }.set(null, null)
        context.getSharedPreferences("desk", 0).edit().clear().commit()
        context.getSharedPreferences("guard", 0).edit().clear().commit()
        Guard.running = false
        Desk.load(context)
    }

    @Test fun linksOnlyOneNearbyPairedLaptopWithoutAsking() {
        val air = Nearby(Laptop("02:00:00:00:00:01", "Air"), -50, paired = true)
        assertEquals(air.laptop, autoLink(listOf(air)))
        assertNull("an unpaired laptop takes a tap", autoLink(listOf(air.copy(paired = false))))
        assertNull(
            "several laptops take a tap",
            autoLink(listOf(air, Nearby(Laptop("02:00:00:00:00:02", "Pro"), -60, paired = true))),
        )
        assertNull(autoLink(emptyList()))
    }

    @Test fun newGuardStartsWhileLockedAndCoversTheOpenApp() {
        val context = RuntimeEnvironment.getApplication()
        fresh(context)
        val app = "com.instagram.android"
        Desk.setBlocked(app, true)
        Desk.setLocked(true)
        Desk.setOpenApp(app)

        val guard = Robolectric.setupService(Guard::class.java)
        connect(guard)
        val started = shadowOf(context).nextStartedActivity
        assertNotNull("a new service covers the app that was open", started)
        assertEquals(BlockedActivity::class.java.name, started.component?.className)
        assertEquals(app, started.getStringExtra("app"))
        guard.onUnbind(null)
    }

    @Test fun lowLatencyScanKeepsEvidence() {
        val context = RuntimeEnvironment.getApplication()
        fresh(context)
        shadowOf(context).grantPermissions(BLUETOOTH_SCAN, BLUETOOTH_CONNECT)
        val adapter = BluetoothAdapter.getDefaultAdapter()
        shadowOf(adapter).setEnabled(true)
        val device = adapter.getRemoteDevice("02:00:00:00:00:01")
        val laptop = Laptop(device.address, "Air")
        Desk.link(listOf(laptop))
        Desk.setBlocked("com.instagram.android", true)
        Desk.setLocked(false)

        val guard = Robolectric.setupService(Guard::class.java)
        connect(guard)
        val scanner = adapter.bluetoothLeScanner
        val shadowScanner = shadowOf(scanner)
        assertEquals(
            ScanSettings.SCAN_MODE_BALANCED,
            shadowScanner.activeScans.last().scanSettings()!!.scanMode,
        )

        val proximity = Guard::class.java.getDeclaredField("proximity").apply { isAccessible = true }
            .get(guard) as Proximity
        proximity.heard(laptop.address, -45, SystemClock.elapsedRealtime())
        Guard::class.java.getDeclaredField("openApp").apply { isAccessible = true }
            .set(guard, "com.instagram.android")
        ShadowSystemClock.advanceBy(Duration.ofSeconds(9))
        Guard::class.java.getDeclaredMethod("tick").apply { isAccessible = true }.invoke(guard)

        assertEquals(
            ScanSettings.SCAN_MODE_LOW_LATENCY,
            shadowScanner.activeScans.last().scanSettings()!!.scanMode,
        )
        assertTrue(
            "changing scan mode must not reset the evidence",
            proximity.strengths(SystemClock.elapsedRealtime()).containsKey(laptop.address),
        )
        guard.onUnbind(null)
    }

    @Test fun returnsFromAccessibilityOnlyWhenSetupAsked() {
        val context = RuntimeEnvironment.getApplication()
        fresh(context)
        Desk.askReturn()
        val guard = Robolectric.setupService(Guard::class.java)
        connect(guard)
        val started = shadowOf(context).nextStartedActivity
        assertNotNull(started)
        assertEquals(MainActivity::class.java.name, started.component?.className)
        guard.onUnbind(null)

        fresh(context)
        val second = Robolectric.setupService(Guard::class.java)
        connect(second)
        assertNull("a reboot must not open the app", shadowOf(context).nextStartedActivity)
        second.onUnbind(null)
    }

    @Test fun updateKeepsTheReachItHad() {
        val context = RuntimeEnvironment.getApplication()
        Desk::class.java.getDeclaredField("prefs").apply { isAccessible = true }.set(null, null)
        context.getSharedPreferences("desk", 0).edit()
            .putStringSet("laptops", setOf("02:00:00:00:00:01 Air"))
            .putInt("edge", -73)
            .putBoolean("locked", true)
            .commit()
        Desk.load(context)
        assertEquals(-73, Desk.state.value.edge)
        assertEquals(1, Desk.state.value.laptops.size)
    }

    @Test fun notificationPostsOncePerStopAndClearsWhenServiceRuns() {
        val context = RuntimeEnvironment.getApplication()
        fresh(context)
        shadowOf(context).grantPermissions(POST_NOTIFICATIONS)
        Desk.link(listOf(Laptop("02:00:00:00:00:01", "Air")))
        val component = ComponentName(context, Guard::class.java)
        Settings.Secure.putInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        Settings.Secure.putString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            component.flattenToString(),
        )
        Guard.running = false
        Check.check(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        val notifications = shadowOf(manager)
        assertEquals(1, notifications.size())
        val posted = notifications.getNotification(1)
        val text = posted.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        assertEquals("Android turned Deskmate off. Turn it on again under Accessibility.", text)

        // Dismissing it behind the app's back must not make the same stop post twice.
        manager.cancel(1)
        assertEquals(0, notifications.size())
        Check.check(context)
        assertEquals(0, notifications.size())

        Guard.running = true
        Check.check(context)
        Guard.running = false
        Check.check(context)
        assertEquals("a new stop posts again", 1, notifications.size())
        Check.clear(context)
        Guard.running = false
    }

    @Test fun pairedLaptopGetsItsNameFromTheUuidAddress() {
        val context = RuntimeEnvironment.getApplication()
        fresh(context)
        val pro = Laptop("02:00:00:00:00:02", "Mihir’s MacBook Pro")
        context.getSharedPreferences("desk", 0).edit()
            .putStringSet("laptops", setOf("${pro.address} ${pro.address}")).commit()
        Desk::class.java.getDeclaredField("prefs").apply { isAccessible = true }.set(null, null)
        Desk.load(context)
        assertEquals("a saved address shows as Laptop", "Laptop", Desk.state.value.laptops.single().name)

        shadowOf(context).grantPermissions(BLUETOOTH_SCAN, BLUETOOTH_CONNECT)
        val adapter = BluetoothAdapter.getDefaultAdapter()
        shadowOf(adapter).setEnabled(true)
        val bonded = adapter.getRemoteDevice(pro.address)
        shadowOf(bonded).setAlias(pro.name)
        shadowOf(adapter).setBondedDevices(setOf(bonded))
        val sender = adapter.getRemoteDevice("7A:11:22:33:44:55")
        val scanner = requireNotNull(adapter.bluetoothLeScanner)
        shadowOf(scanner).addScanResult(
            ScanResult(sender, advertisement("DE5C3A7E-6B1D-4F0A-9C27-020000000002"), -55, 0L),
        )
        var found = emptyList<Nearby>()
        val discovery = Discovery(context) { found = it }
        discovery.start()
        shadowOf(Looper.getMainLooper()).idle()
        val one = found.single()
        assertEquals(pro.address, one.laptop.address)
        assertEquals(pro.name, one.laptop.name)
        assertTrue(one.paired)
        assertEquals("saved placeholder is replaced by the name", pro.name, Desk.state.value.laptops.single().name)
        assertEquals(
            setOf("${pro.address} ${pro.name}"),
            context.getSharedPreferences("desk", 0).getStringSet("laptops", null),
        )
        discovery.stop()

        val unnamed = adapter.getRemoteDevice("02:00:00:00:00:09")
        shadowOf(unnamed).setBluetoothClass(
            BluetoothClass::class.java.getDeclaredConstructor(Int::class.java).apply { isAccessible = true }
                .newInstance(0x38010C),
        )
        shadowOf(adapter).setBondedDevices(setOf(unnamed))
        assertEquals("Laptop", adapter.pairedLaptops().single().name)
    }

    @Test fun unpairedLaptopWaitsForItsNameAndFallsBackToLaptop() {
        val context = RuntimeEnvironment.getApplication()
        fresh(context)
        shadowOf(context).grantPermissions(BLUETOOTH_SCAN, BLUETOOTH_CONNECT)
        val adapter = BluetoothAdapter.getDefaultAdapter()
        shadowOf(adapter).setEnabled(true)
        shadowOf(adapter).setBondedDevices(emptySet())
        val laptop = Laptop("02:00:00:00:00:03", "Mihir’s MacBook Air")
        Desk.link(listOf(Laptop(laptop.address, "Laptop")))
        val sender = adapter.getRemoteDevice("7A:11:22:33:44:66")
        val scanner = requireNotNull(adapter.bluetoothLeScanner)
        shadowOf(scanner).addScanResult(
            ScanResult(sender, advertisement("DE5C3A7E-6B1D-4F0A-9C27-020000000003"), -60, 0L),
        )
        var found = emptyList<Nearby>()
        val discovery = Discovery(context) { found = it }
        discovery.start()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("unpaired stays hidden until named or 3 seconds pass", found.isEmpty())
        Discovery::class.java.getDeclaredMethod("updateName", String::class.java, String::class.java)
            .apply { isAccessible = true }
            .invoke(discovery, laptop.address, laptop.name)
        assertEquals(laptop.name, found.single().laptop.name)
        assertFalse(found.single().paired)
        assertEquals("linked placeholder gets the GATT name", laptop.name, Desk.state.value.laptops.single().name)
        discovery.stop()

        found = emptyList()
        val second = Discovery(context) { found = it }
        second.start()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2_900))
        assertTrue(found.isEmpty())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
        assertEquals("Laptop", found.single().laptop.name)
        assertFalse(found.single().laptop.name.contains(":"))
        second.stop()
    }

    @Test fun checkWaitsBeforeWarningAndStaysQuietIfServiceBinds() {
        val context = RuntimeEnvironment.getApplication()
        fresh(context)
        shadowOf(context).grantPermissions(POST_NOTIFICATIONS)
        Desk.link(listOf(Laptop("02:00:00:00:00:01", "Air")))
        val component = ComponentName(context, Guard::class.java)
        Settings.Secure.putInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        Settings.Secure.putString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            component.flattenToString(),
        )
        Guard.running = false
        val manager = context.getSystemService(NotificationManager::class.java)
        val notifications = shadowOf(manager)

        CheckReceiver().onReceive(context, Intent(Check.ACTION))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(9_000))
        assertEquals("no warning before the service has time to bind", 0, notifications.size())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2_000))
        assertEquals(1, notifications.size())

        Guard.running = true
        Check.clear(context)
        fresh(context)
        Desk.link(listOf(Laptop("02:00:00:00:00:01", "Air")))
        Guard.running = false
        CheckReceiver().onReceive(context, Intent(Check.ACTION))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(5_000))
        Guard.running = true
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(6_000))
        assertEquals("a service that binds during the wait is not a stop", 0, notifications.size())
        Check.clear(context)
        Guard.running = false
    }

    @Test fun coversOnlyBlockedAppsAndOnlyWhileLocked() {
        val context = RuntimeEnvironment.getApplication()
        Desk.load(context)
        Desk.setBlocked("com.instagram.android", true)
        val guard = Robolectric.setupService(Guard::class.java)
        fun open(app: String): String? {
            @Suppress("DEPRECATION")
            guard.onAccessibilityEvent(
                AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED).apply {
                    packageName = app
                    className = "$app.Main"
                },
            )
            return shadowOf(context).nextStartedActivity?.component?.className
        }

        assertNull(open("com.instagram.android"))
        Desk.setLocked(true)
        assertEquals(BlockedActivity::class.java.name, open("com.instagram.android"))
        assertNull(open("com.google.android.dialer"))

        Desk.setBlocked("com.instagram.android", false)
        assertTrue("a locked list only grows", "com.instagram.android" in Desk.state.value.blocked)
    }
}
