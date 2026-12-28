package `in`.mihirj.deskmate

import android.Manifest.permission.BLUETOOTH_CONNECT
import android.Manifest.permission.BLUETOOTH_SCAN
import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * Looks for linked laptops and covers blocked apps while one is near.
 *
 * Android keeps an accessibility service running and restarts it after a reboot, so this needs no
 * foreground service or notification. It looks only while the screen is on: with the screen off
 * there is nothing to block, and the last decision holds until the phone can check again.
 */
class Guard : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private val adapter: BluetoothAdapter?
        get() = getSystemService(BluetoothManager::class.java)?.adapter

    private lateinit var proximity: Proximity

    private var scanning = false
    private var scanStartedAt = -SCAN_GAP_MS
    private var scanMode = ScanSettings.SCAN_MODE_BALANCED
    private var registered = false
    private var openApp: String? = null

    private val worker = Executors.newSingleThreadExecutor()
    private var trying = false

    /** When the last connection attempt to each laptop ended. */
    private val triedAt = HashMap<String, Long>()

    private val scan = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            safely("scan") {
                val address = Beacon.addressIn(result.scanRecord) ?: return@safely
                val linked = Desk.state.value.laptops.firstOrNull { it.address.equals(address, true) }?.address ?: return@safely
                if (result.rssi >= 0) return@safely // 127 means the radio could not measure it.
                if (::proximity.isInitialized) proximity.heard(linked, result.rssi, SystemClock.elapsedRealtime())
            }
        }

        override fun onScanFailed(errorCode: Int) {
            safely("scan failed") { scanLost() }
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            safely("guard receiver") {
                when (intent.action) {
                    Intent.ACTION_SCREEN_OFF -> stopScan()
                    // Android drops scans when Bluetooth turns off without telling the app.
                    BluetoothAdapter.ACTION_STATE_CHANGED -> if (!adapterEnabled()) scanLost()
                    BluetoothDevice.ACTION_ACL_CONNECTED ->
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                            ?.let { if (::proximity.isInitialized) proximity.tried(it.address, reached = true) }
                }
                tick()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        running = true
        safely("create") {
            Desk.load(this)
            Check.clear(this)
            Check.schedule(this)
        }
    }

    override fun onServiceConnected() {
        safely("connect") {
            running = true
            Desk.load(this)
            Check.clear(this)
            proximity = Proximity(Desk.state.value.locked)
            openApp = Desk.state.value.openApp
            if (!registered) {
                registerReceiver(
                    receiver,
                    IntentFilter(Intent.ACTION_SCREEN_ON).apply {
                        addAction(Intent.ACTION_SCREEN_OFF)
                        addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                        addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                    },
                    RECEIVER_NOT_EXPORTED,
                )
                registered = true
            }
            if (Desk.takeReturn()) {
                startActivity(
                    Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                )
            }
        }
        tick()
        safely("connect cover") {
            if (Desk.state.value.locked) openApp?.let(::coverIfBlocked)
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        running = false
        safely("unbind") { cleanup() }
        return false
    }

    override fun onDestroy() {
        running = false
        safely("destroy") { cleanup() }
        super.onDestroy()
    }

    private fun cleanup() {
        handler.removeCallbacksAndMessages(null)
        if (registered) {
            try {
                unregisterReceiver(receiver)
            } catch (_: IllegalArgumentException) {
            }
            registered = false
        }
        worker.shutdown()
        stopScan()
        Desk.hear(Ear.SERVICE_OFF, emptyMap(), emptySet())
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        safely("accessibility") {
            val app = event?.packageName?.toString() ?: return@safely
            val ownCover = app == packageName &&
                event.className?.toString()?.endsWith("BlockedActivity") == true
            // Keyboards and dialogs send this event too; only an activity means another app opened.
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && isActivity(app, event.className)) {
                if (!ownCover) {
                    val opened = app != openApp
                    openApp = app
                    Desk.setOpenApp(app)
                    if (opened && app in Desk.state.value.blocked) {
                        triedAt.values.removeAll { SystemClock.elapsedRealtime() - it > FRESH_MS }
                        tick()
                    }
                }
            }
            coverIfBlocked(app)
        }
    }

    private fun tick() {
        handler.removeCallbacks(tick)
        var screenOn = true
        safely("tick") {
            screenOn = getSystemService(PowerManager::class.java)?.isInteractive == true
            if (screenOn && ::proximity.isInitialized) runTick()
        }
        if (screenOn) handler.postDelayed(tick, TICK_MS)
    }

    private fun runTick() {
        val ear = when {
            !mayUseBluetooth() -> Ear.NOT_ALLOWED
            adapter == null || !adapterEnabled() -> Ear.BLUETOOTH_OFF
            else -> Ear.LISTENING
        }
        val desk = Desk.state.value
        val linked = desk.laptops.map { it.address }.toSet()
        proximity.enterDbm = desk.edge
        proximity.measured = desk.measured
        if (ear == Ear.LISTENING) {
            proximity.paired = try {
                adapter?.bondedAddresses()
            } catch (_: SecurityException) {
                null
            }
            keepScanning(lowLatency = openApp?.let { it in desk.blocked } == true)
            tryNext(linked)
        } else if (scanning) {
            stopScan()
        }

        val now = SystemClock.elapsedRealtime()
        val locked = proximity.update(linked, now)
        Desk.hear(
            ear,
            proximity.strengths(now).filterKeys { key -> linked.any { it.equals(key, true) } },
            proximity.reached.filter { key -> linked.any { it.equals(key, true) } }.toSet(),
        )
        if (locked != desk.locked) {
            Desk.setLocked(locked)
            openApp?.let(::coverIfBlocked)
        }
    }

    private val tick = Runnable { tick() }

    private fun coverIfBlocked(app: String) {
        val desk = Desk.state.value
        if (!desk.locked || app !in desk.blocked) return
        try {
            startActivity(BlockedActivity.intent(this, app))
        } catch (_: SecurityException) {
        }
    }

    /**
     * Tries the linked laptop that has waited longest. Looking for a laptop that is not there keeps
     * the radio busy for seconds, which can make music on Bluetooth headphones stutter. So this
     * tries once when the screen turns on, and repeats only when the answer matters.
     */
    private fun tryNext(linked: Set<String>) {
        if (trying || !scanning) return
        val now = SystemClock.elapsedRealtime()
        val watching = openApp == packageName || openApp?.let { it in Desk.state.value.blocked } == true
        val address = linked.filter { proximity.needsTry(it) }.filter {
            val gap = when {
                proximity.isInDoubt(it) -> RETRY_MS
                !watching -> return@filter it !in triedAt
                proximity.locked || openApp == packageName -> LOCKED_GAP_MS
                else -> OPEN_GAP_MS
            }
            now - (triedAt[it] ?: -gap) >= gap
        }.minByOrNull { triedAt[it] ?: -1 } ?: return
        trying = true
        val radio = adapter
        try {
            worker.execute {
                var answered = false
                var reached = false
                safely("worker") {
                    try {
                        reached = radio?.canReach(address) ?: false
                        answered = true
                    } catch (_: SecurityException) {
                    }
                }
                safely("worker result") {
                    handler.post {
                        safely("worker tick") {
                            if (worker.isShutdown) return@safely
                            trying = false
                            if (answered) {
                                triedAt[address] = SystemClock.elapsedRealtime()
                                if (mayUseBluetooth() && adapterEnabled()) proximity.tried(address, reached)
                            }
                            tick()
                        }
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            trying = false
        }
    }

    /**
     * Android ignores an app that starts more than five scans in 30 seconds, and slows down a scan
     * that runs for ten minutes, so starts are spaced out and long scans restarted.
     */
    @SuppressLint("MissingPermission") // tick() checks it.
    private fun keepScanning(lowLatency: Boolean) {
        val now = SystemClock.elapsedRealtime()
        val radio = adapter ?: return
        val scanner = try {
            radio.bluetoothLeScanner
        } catch (_: SecurityException) {
            null
        } ?: return
        val desired = if (lowLatency) ScanSettings.SCAN_MODE_LOW_LATENCY else ScanSettings.SCAN_MODE_BALANCED
        val age = now - scanStartedAt
        val refresh = scanning && age >= SCAN_REFRESH_MS
        val modeChange = scanning && scanMode != desired && age >= SCAN_GAP_MS
        if (scanning && !refresh && !modeChange) return
        if (!scanning && age < SCAN_GAP_MS) return
        val wasScanning = scanning
        if (wasScanning) try {
            scanner.stopScan(scan)
        } catch (_: SecurityException) {
        } catch (_: IllegalStateException) {
        }
        scanning = true
        scanStartedAt = now
        scanMode = desired
        if (!wasScanning) {
            proximity.listen(since = scanStartedAt)
            triedAt.clear()
        }
        try {
            scanner.startScan(
                listOf(Beacon.filter),
                ScanSettings.Builder().setScanMode(desired).build(),
                scan,
            )
        } catch (_: SecurityException) {
            scanLost()
        } catch (_: IllegalStateException) {
            scanLost()
        }
    }

    @SuppressLint("MissingPermission") // A scan only starts with the permission.
    private fun stopScan() {
        if (scanning) try {
            if (adapterEnabled()) adapter?.bluetoothLeScanner?.stopScan(scan)
        } catch (_: SecurityException) {
        } catch (_: IllegalStateException) {
        }
        scanLost()
    }

    private fun scanLost() {
        scanning = false
        if (::proximity.isInitialized) proximity.listen(since = null)
    }

    private fun adapterEnabled(): Boolean = try {
        adapter?.isEnabled == true
    } catch (_: SecurityException) {
        false
    }

    private fun isActivity(app: String, className: CharSequence?): Boolean = try {
        packageManager.getActivityInfo(ComponentName(app, className.toString()), 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    companion object {
        /** Whether Android has this service bound right now. */
        @Volatile var running = false

        const val TICK_MS = 1_000L
        const val SCAN_GAP_MS = 8_000L
        const val SCAN_REFRESH_MS = 5 * 60_000L

        /** An answer younger than this still counts when a blocked app opens. */
        const val FRESH_MS = 5_000L
        const val RETRY_MS = 3_000L
        const val LOCKED_GAP_MS = 10_000L
        const val OPEN_GAP_MS = 60_000L
    }
}

fun Context.mayUseBluetooth() = listOf(BLUETOOTH_SCAN, BLUETOOTH_CONNECT)
    .all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
