package `in`.mihirj.deskmate

import android.Manifest.permission.BLUETOOTH_CONNECT
import android.Manifest.permission.BLUETOOTH_SCAN
import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.ScanRecord
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Looper
import android.os.PowerManager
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
import java.util.Collections
import java.util.IdentityHashMap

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

    private fun installPackage(context: Context, pkg: String) {
        shadowOf(context.packageManager).installPackage(PackageInfo().apply {
            packageName = pkg
            applicationInfo = ApplicationInfo().apply { packageName = pkg }
        })
    }

    private fun guardEvent(guard: Guard, app: String, className: String) {
        @Suppress("DEPRECATION")
        guard.onAccessibilityEvent(
            AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED).apply {
                packageName = app
                this.className = className
            },
        )
    }

    private fun connect(guard: Guard) {
        Guard::class.java.getDeclaredMethod("onServiceConnected").apply { isAccessible = true }.invoke(guard)
    }

    private fun tickGuard(guard: Guard) {
        Guard::class.java.getDeclaredMethod("tick").apply { isAccessible = true }.invoke(guard)
    }

    private fun guardField(guard: Guard, name: String): Any? =
        Guard::class.java.getDeclaredField(name).apply { isAccessible = true }.get(guard)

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
            "a fresh scan starts in low latency",
            ScanSettings.SCAN_MODE_LOW_LATENCY,
            shadowScanner.activeScans.last().scanSettings()!!.scanMode,
        )
        val tick = Guard::class.java.getDeclaredMethod("tick").apply { isAccessible = true }
        ShadowSystemClock.advanceBy(Duration.ofSeconds(19))
        tick.invoke(guard)
        assertEquals(
            ScanSettings.SCAN_MODE_BALANCED,
            shadowScanner.activeScans.last().scanSettings()!!.scanMode,
        )

        val proximity = Guard::class.java.getDeclaredField("proximity").apply { isAccessible = true }
            .get(guard) as Proximity
        proximity.heard(laptop.address, -45, SystemClock.elapsedRealtime())
        Guard::class.java.getDeclaredField("openApp").apply { isAccessible = true }
            .set(guard, "com.instagram.android")
        tick.invoke(guard)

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

    @Test fun scanStartsStayWithinAndroidBudget() {
        val context = RuntimeEnvironment.getApplication()
        fresh(context)
        shadowOf(context).grantPermissions(BLUETOOTH_SCAN, BLUETOOTH_CONNECT)
        val adapter = BluetoothAdapter.getDefaultAdapter()
        shadowOf(adapter).setEnabled(true)
        val device = adapter.getRemoteDevice("02:00:00:00:00:01")
        Desk.link(listOf(Laptop(device.address, "Air")))
        val guard = Robolectric.setupService(Guard::class.java)
        connect(guard)
        val openApp = Guard::class.java.getDeclaredField("openApp").apply { isAccessible = true }
        val walking = Guard::class.java.getDeclaredField("walkingUntil").apply { isAccessible = true }
        val startsField = Guard::class.java.getDeclaredField("scanStarts").apply { isAccessible = true }
        val receiver = Guard::class.java.getDeclaredField("receiver").apply { isAccessible = true }
            .get(guard) as BroadcastReceiver
        val tick = Guard::class.java.getDeclaredMethod("tick").apply { isAccessible = true }
        val shadowPower = shadowOf(context.getSystemService(PowerManager::class.java))
        val shadowScanner = shadowOf(requireNotNull(adapter.bluetoothLeScanner))
        val shadowStarts = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
        fun observeScan(): Int? {
            val active = shadowScanner.activeScans.lastOrNull() ?: return null
            shadowStarts.add(active)
            return active.scanSettings()?.scanMode
        }
        val seen = HashSet<Long>()
        val allStarts = ArrayList<Long>()
        fun capture() {
            @Suppress("UNCHECKED_CAST")
            val current = startsField.get(guard) as Collection<Long>
            for (at in current) if (seen.add(at)) allStarts.add(at)
        }
        capture()
        observeScan()

        val startsPerOn = ArrayList<Int>()
        val modesOn = ArrayList<Int?>()
        val modesAfterTick = ArrayList<Int?>()
        repeat(3) {
            shadowPower.setIsInteractive(false)
            receiver.onReceive(context, Intent(Intent.ACTION_SCREEN_OFF))
            capture()
            ShadowSystemClock.advanceBy(Duration.ofMillis(500))
            val before = shadowStarts.size
            shadowPower.setIsInteractive(true)
            receiver.onReceive(context, Intent(Intent.ACTION_SCREEN_ON))
            capture()
            modesOn.add(observeScan())
            ShadowSystemClock.advanceBy(Duration.ofSeconds(1))
            tick.invoke(guard)
            capture()
            modesAfterTick.add(observeScan())
            startsPerOn.add(shadowStarts.size - before)
        }

        val other = "com.example.other"
        for (step in 1..120) {
            ShadowSystemClock.advanceBy(Duration.ofSeconds(1))
            openApp.set(guard, if (step % 11 == 0) context.packageName else other)
            walking.setLong(guard, 0L)
            tick.invoke(guard)
            capture()
        }
        for (step in 0 until 180) {
            ShadowSystemClock.advanceBy(Duration.ofSeconds(1))
            openApp.set(guard, other)
            if (step % 18 == 0) {
                walking.setLong(guard, SystemClock.elapsedRealtime() + Guard.WALK_HOLD_MS)
            }
            tick.invoke(guard)
            capture()
        }
        guard.onUnbind(null)
        val sorted = allStarts.sorted()
        var most = 0
        for (i in sorted.indices) {
            var j = i
            while (j < sorted.size && sorted[j] - sorted[i] <= Guard.SCAN_WINDOW_MS) j++
            most = maxOf(most, j - i)
        }
        assertEquals(
            "screen-on starts=$startsPerOn modes on=$modesOn after tick=$modesAfterTick shadow=${shadowStarts.size}",
            listOf(1, 1, 1),
            startsPerOn,
        )
        assertEquals(
            "screen-on modes=$modesOn after tick=$modesAfterTick",
            List(3) { ScanSettings.SCAN_MODE_LOW_LATENCY },
            modesOn,
        )
        assertEquals(
            "screen-on modes after tick=$modesAfterTick",
            List(3) { ScanSettings.SCAN_MODE_LOW_LATENCY },
            modesAfterTick,
        )
        assertTrue("started ${sorted.size} scans", sorted.size >= 8)
        assertTrue("started $most scans in 30 s", most <= 5)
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
        assertTrue("a locked list cannot change", "com.instagram.android" in Desk.state.value.blocked)
    }

    @Test fun callScreenOverBlockedAppGetsNoCover() {
        val context = RuntimeEnvironment.getApplication()
        fresh(context)
        val insta = "com.instagram.android"
        val call = "com.example.incallui"
        installPackage(context, insta)
        val pm = shadowOf(context.packageManager)
        pm.addActivityIfNotPresent(ComponentName(insta, "$insta.Main"))
        installPackage(context, call)
        val service = ComponentName(call, "$call.InCallService")
        pm.addServiceIfNotPresent(service)
        pm.addIntentFilterForService(service, IntentFilter("android.telecom.InCallService"))
        Desk.setBlocked(insta, true)
        Desk.setLocked(false)
        val guard = Robolectric.setupService(Guard::class.java)
        connect(guard)
        guardEvent(guard, insta, "$insta.Main")
        guardEvent(guard, call, "$call.InCallActivity")
        assertEquals("the call screen is the app in front", call, Desk.state.value.openApp)

        val proximity = Guard::class.java.getDeclaredField("proximity").apply { isAccessible = true }
            .get(guard) as Proximity
        val laptop = "02:00:00:00:00:01"
        val now = SystemClock.elapsedRealtime()
        proximity.listen(now)
        proximity.enterDbm = Desk.state.value.edge
        proximity.measured = setOf(laptop)
        proximity.heard(laptop, -50, now)
        val decide = Guard::class.java.getDeclaredMethod(
            "decide", Long::class.javaPrimitiveType, Ear::class.java, Set::class.java, Boolean::class.javaPrimitiveType,
        ).apply { isAccessible = true }
        decide.invoke(guard, now, Ear.LISTENING, setOf(laptop), false)
        assertTrue(Desk.state.value.locked)
        assertNull("a call screen over a blocked app gets no cover", shadowOf(context).nextStartedActivity)
        guard.onUnbind(null)
    }

    @Test fun overlayWindowsDoNotCountAsAnotherApp() {
        val context = RuntimeEnvironment.getApplication()
        fresh(context)
        val insta = "com.instagram.android"
        installPackage(context, insta)
        shadowOf(context.packageManager).addActivityIfNotPresent(ComponentName(insta, "$insta.Main"))
        Desk.setBlocked(insta, true)
        Desk.setLocked(false)
        val guard = Robolectric.setupService(Guard::class.java)
        connect(guard)
        guardEvent(guard, insta, "$insta.Main")
        assertEquals(insta, Desk.state.value.openApp)
        guardEvent(guard, "com.google.android.inputmethod.latin", "com.google.android.inputmethod.latin.LatinIME")
        guardEvent(guard, "android", "android.app.AlertDialog")
        guardEvent(guard, "com.android.systemui", "com.android.systemui.shade.NotificationShadeWindowView")
        assertEquals("keyboard, dialog and shade stay in the app behind them", insta, Desk.state.value.openApp)
        assertNull(shadowOf(context).nextStartedActivity)
        guard.onUnbind(null)
    }

    private fun pairedGuard(
        context: Application,
        laptop: Laptop,
        measured: Boolean,
        openApp: String? = null,
    ): Guard {
        shadowOf(context).grantPermissions(BLUETOOTH_SCAN, BLUETOOTH_CONNECT)
        val adapter = BluetoothAdapter.getDefaultAdapter()
        shadowOf(adapter).setEnabled(true)
        val device = adapter.getRemoteDevice(laptop.address)
        shadowOf(adapter).setBondedDevices(setOf(device))
        Desk.link(listOf(laptop))
        if (measured) Desk.hear(Ear.LISTENING, mapOf(laptop.address to -50), emptySet())
        Desk.setLocked(false)
        if (openApp != null) Desk.setOpenApp(openApp)
        val guard = Robolectric.setupService(Guard::class.java)
        connect(guard)
        return guard
    }

    @Test fun notHeardWaitsEightSecondsAfterListeningStarts() {
        val context = RuntimeEnvironment.getApplication()
        fresh(context)
        val laptop = Laptop("02:00:00:00:00:01", "Air")
        val guard = pairedGuard(context, laptop, measured = false)
        ShadowSystemClock.advanceBy(Duration.ofMillis(7_999))
        tickGuard(guard)
        assertFalse("seven seconds is not enough", Desk.state.value.notHeard)
        ShadowSystemClock.advanceBy(Duration.ofMillis(1))
        tickGuard(guard)
        assertTrue("after eight seconds with no reading it is not heard", Desk.state.value.notHeard)
        guard.onUnbind(null)
    }

    @Test fun stoppedNeedsRecentAnswerAndExpiresAfterThirtySeconds() {
        val context = RuntimeEnvironment.getApplication()
        fresh(context)
        val laptop = Laptop("02:00:00:00:00:01", "Air")
        val guard = pairedGuard(context, laptop, measured = true)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(8))
        tickGuard(guard)
        assertTrue(Desk.state.value.notHeard)

        val device = BluetoothAdapter.getDefaultAdapter().getRemoteDevice(laptop.address)
        val receiver = guardField(guard, "receiver") as BroadcastReceiver
        receiver.onReceive(
            context,
            Intent(BluetoothDevice.ACTION_ACL_CONNECTED).putExtra(BluetoothDevice.EXTRA_DEVICE, device),
        )
        assertEquals(laptop.address, Desk.state.value.stopped)
        assertTrue(Desk.state.value.notHeard)

        ShadowSystemClock.advanceBy(Duration.ofMillis(29_999))
        tickGuard(guard)
        assertEquals("the answer is still recent", laptop.address, Desk.state.value.stopped)
        ShadowSystemClock.advanceBy(Duration.ofMillis(2))
        tickGuard(guard)
        assertNull("old evidence expires", Desk.state.value.stopped)
        assertTrue("silence still shows the not-heard state", Desk.state.value.notHeard)
        guard.onUnbind(null)
    }

    @Test fun hearingTheLaptopAgainClearsStopped() {
        val context = RuntimeEnvironment.getApplication()
        fresh(context)
        val laptop = Laptop("02:00:00:00:00:01", "Air")
        val guard = pairedGuard(context, laptop, measured = true)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(8))
        tickGuard(guard)
        val receiver = guardField(guard, "receiver") as BroadcastReceiver
        val device = BluetoothAdapter.getDefaultAdapter().getRemoteDevice(laptop.address)
        receiver.onReceive(
            context,
            Intent(BluetoothDevice.ACTION_ACL_CONNECTED).putExtra(BluetoothDevice.EXTRA_DEVICE, device),
        )
        assertEquals(laptop.address, Desk.state.value.stopped)

        val proximity = guardField(guard, "proximity") as Proximity
        val now = SystemClock.elapsedRealtime()
        proximity.heard(laptop.address, -80, now)
        tickGuard(guard)
        assertFalse(Desk.state.value.notHeard)
        assertNull(Desk.state.value.stopped)
        assertFalse(proximity.stopped(laptop.address, now))
        guard.onUnbind(null)
    }

    @Test fun noStoppedAttemptWhileAnotherAppIsOpen() {
        val context = RuntimeEnvironment.getApplication()
        fresh(context)
        val laptop = Laptop("02:00:00:00:00:01", "Air")
        val guard = pairedGuard(context, laptop, measured = true, openApp = "com.example.other")
        @Suppress("UNCHECKED_CAST")
        val triedAt = guardField(guard, "triedAt") as Map<String, Long>
        ShadowSystemClock.advanceBy(Duration.ofSeconds(8))
        tickGuard(guard)
        assertFalse("another app in front must not start the probe", guardField(guard, "trying") as Boolean)
        assertTrue(triedAt.isEmpty())

        Guard::class.java.getDeclaredField("openApp").apply { isAccessible = true }
            .set(guard, context.packageName)
        tickGuard(guard)
        assertTrue("Home in front starts the probe", guardField(guard, "trying") as Boolean)
        guard.onUnbind(null)
    }
}
