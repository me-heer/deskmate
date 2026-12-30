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
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import kotlin.math.sqrt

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
    private var scanStartedAt = 0L
    private var scanMode = ScanSettings.SCAN_MODE_BALANCED
    private var registered = false
    private var openApp: String? = null
    private var ear = Ear.SERVICE_OFF
    private var listeningSince = 0L
    private var lowUntil = 0L
    private var lastDecisionAt = -DECIDE_MS
    private val scanStarts = ArrayDeque<Long>()

    private var sensorRegistered = false
    private var accelerometer: Sensor? = null
    private var accelerometerChecked = false
    @Volatile private var walkingUntil = 0L
    private val acceleration = FloatArray(SENSOR_SAMPLES)
    private val accelerationTimes = LongArray(SENSOR_SAMPLES)
    private var accelerationHead = 0
    private var accelerationCount = 0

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
                if (::proximity.isInitialized) {
                    val now = SystemClock.elapsedRealtime()
                    proximity.heard(linked, result.rssi, now)
                    if (now - lastDecisionAt >= DECIDE_MS) {
                        lastDecisionAt = now
                        val desk = Desk.state.value
                        decide(now, ear, desk.laptops.map { it.address }.toSet(), isMoving(now))
                    }
                }
            }
        }

        override fun onScanFailed(errorCode: Int) {
            safely("scan failed") { scanLost() }
        }
    }

    private val accelerationListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            safely("sensor") {
                if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return@safely
                val v = event.values
                val length = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
                val t = event.timestamp
                acceleration[accelerationHead] = length
                accelerationTimes[accelerationHead] = t
                accelerationHead = (accelerationHead + 1) % SENSOR_SAMPLES
                if (accelerationCount < SENSOR_SAMPLES) accelerationCount++
                var n = 0
                var sum = 0f
                var squares = 0f
                var i = 0
                while (i < accelerationCount) {
                    val idx = (accelerationHead - 1 - i + SENSOR_SAMPLES) % SENSOR_SAMPLES
                    if (t - accelerationTimes[idx] > SENSOR_WINDOW_NS) break
                    val value = acceleration[idx]
                    sum += value
                    squares += value * value
                    n++
                    i++
                }
                if (n >= 2) {
                    val mean = sum / n
                    val variance = (squares / n - mean * mean).coerceAtLeast(0f)
                    if (sqrt(variance) > WALK_STD) {
                        walkingUntil = SystemClock.elapsedRealtime() + WALK_HOLD_MS
                    }
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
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
                            ?.let {
                                if (::proximity.isInitialized) {
                                    proximity.tried(it.address, reached = true, now = SystemClock.elapsedRealtime())
                                }
                            }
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
        sensor(false)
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
            sensor(screenOn)
        }
        if (screenOn) handler.postDelayed(tick, TICK_MS)
    }

    private fun runTick() {
        val ear = when {
            !mayUseBluetooth() -> Ear.NOT_ALLOWED
            adapter == null || !adapterEnabled() -> Ear.BLUETOOTH_OFF
            else -> Ear.LISTENING
        }
        this.ear = ear
        val desk = Desk.state.value
        val linked = desk.laptops.map { it.address }.toSet()
        val now = SystemClock.elapsedRealtime()
        val fresh = ear == Ear.LISTENING && !scanning
        val moving = isMoving(now) || fresh
        val lowLatency = lowLatencyWanted(now, desk, moving)
        proximity.enterDbm = desk.edge
        proximity.measured = desk.measured
        if (ear == Ear.LISTENING) {
            proximity.paired = try {
                adapter?.bondedAddresses()
            } catch (_: SecurityException) {
                null
            }
            keepScanning(lowLatency, now)
            tryNext(linked)
        } else if (scanning) {
            stopScan()
        }
        lastDecisionAt = now
        decide(now, ear, linked, isMoving(now))
    }

    private fun decide(now: Long, ear: Ear, linked: Set<String>, moving: Boolean) {
        val desk = Desk.state.value
        proximity.enterDbm = desk.edge
        proximity.measured = desk.measured
        val locked = proximity.update(
            linked,
            now,
            moving,
            lowLatency = scanning && scanMode == ScanSettings.SCAN_MODE_LOW_LATENCY,
        )
        val notHeard = notHeard(ear, linked, now, locked)
        val stopped = if (notHeard && desk.edge != null) {
            linked.firstOrNull { address ->
                desk.measured.any { it.equals(address, true) } &&
                    proximity.paired?.any { it.equals(address, true) } == true &&
                    proximity.stopped(address, now)
            }
        } else {
            null
        }
        Desk.hear(
            ear,
            proximity.strengths(now).filterKeys { key -> linked.any { it.equals(key, true) } },
            proximity.reached.filter { key -> linked.any { it.equals(key, true) } }.toSet(),
            proximity.recent(now).filterKeys { key -> linked.any { it.equals(key, true) } },
            notHeard,
            stopped,
        )
        if (locked != desk.locked) {
            Desk.setLocked(locked)
            openApp?.let(::coverIfBlocked)
        }
    }

    private fun notHeard(ear: Ear, linked: Set<String>, now: Long, locked: Boolean): Boolean =
        ear == Ear.LISTENING && !locked && linked.isNotEmpty() &&
            listeningSince != 0L && now - listeningSince >= Proximity.NOT_HEARD_MS &&
            !proximity.hasReading(linked, now)

    private fun isMoving(now: Long): Boolean =
        now < walkingUntil || (listeningSince != 0L && now - listeningSince < START_MOVING_MS)

    private fun lowLatencyWanted(now: Long, desk: DeskState, moving: Boolean): Boolean {
        val reason = moving ||
            openApp?.let { it in desk.blocked } == true ||
            openApp == packageName
        if (reason) lowUntil = now + LOW_LATENCY_HOLD_MS
        return reason || now < lowUntil
    }

    private fun sensor(on: Boolean) {
        val manager = getSystemService(SensorManager::class.java) ?: return
        if (on) {
            if (sensorRegistered) return
            if (!accelerometerChecked) {
                accelerometerChecked = true
                accelerometer = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            }
            val sensor = accelerometer ?: return
            try {
                if (manager.registerListener(accelerationListener, sensor, SensorManager.SENSOR_DELAY_GAME, handler)) {
                    sensorRegistered = true
                }
            } catch (_: SecurityException) {
            }
        } else if (sensorRegistered) {
            sensorRegistered = false
            try {
                manager.unregisterListener(accelerationListener)
            } catch (_: SecurityException) {
            }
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
        val desk = Desk.state.value
        val watching = openApp == packageName || openApp?.let { it in desk.blocked } == true
        val stopped = openApp == packageName && notHeard(this.ear, linked, now, desk.locked) && desk.edge != null
        val address = linked.filter { address ->
            proximity.needsTry(address) ||
                (stopped &&
                    desk.measured.any { it.equals(address, true) } &&
                    proximity.paired?.any { it.equals(address, true) } == true)
        }.filter {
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
                                val at = SystemClock.elapsedRealtime()
                                triedAt[address] = at
                                if (mayUseBluetooth() && adapterEnabled()) proximity.tried(address, reached, at)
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

    private fun canStartScan(now: Long, fresh: Boolean): Boolean {
        while (scanStarts.isNotEmpty() && now - scanStarts.first() > SCAN_WINDOW_MS) {
            scanStarts.removeFirst()
        }
        return scanStarts.size < if (fresh) SCAN_FRESH_LIMIT else SCAN_SWITCH_LIMIT
    }

    /**
     * Android slows down a scan that runs for ten minutes, so long scans are restarted. Mode changes
     * happen at once while the 30-second start budget allows them.
     */
    @SuppressLint("MissingPermission") // tick() checks it.
    private fun keepScanning(lowLatency: Boolean, now: Long) {
        val radio = adapter ?: return
        val scanner = try {
            radio.bluetoothLeScanner
        } catch (_: SecurityException) {
            null
        } ?: return
        val desired = if (lowLatency) ScanSettings.SCAN_MODE_LOW_LATENCY else ScanSettings.SCAN_MODE_BALANCED
        val refresh = scanning && now - scanStartedAt >= SCAN_REFRESH_MS
        val modeChange = scanning && scanMode != desired
        if (scanning && !refresh && !modeChange) return
        val wasScanning = scanning
        if (!canStartScan(now, fresh = !wasScanning)) return
        if (wasScanning) try {
            scanner.stopScan(scan)
        } catch (_: SecurityException) {
        } catch (_: IllegalStateException) {
        }
        scanning = true
        scanStartedAt = now
        scanMode = desired
        if (!wasScanning) {
            proximity.listen(since = now)
            listeningSince = now
            triedAt.clear()
        }
        scanStarts.addLast(now)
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
        listeningSince = 0L
        lowUntil = 0L
        if (::proximity.isInitialized) proximity.listen(since = null)
    }

    private fun adapterEnabled(): Boolean = try {
        adapter?.isEnabled == true
    } catch (_: SecurityException) {
        false
    }

    private fun isActivity(app: String, className: CharSequence?): Boolean {
        if (className == null) return false
        try {
            packageManager.getActivityInfo(ComponentName(app, className.toString()), 0)
            return true
        } catch (_: PackageManager.NameNotFoundException) {
        }
        return try {
            packageManager.queryIntentServices(Intent(IN_CALL), 0).any { it.serviceInfo.packageName == app }
        } catch (_: SecurityException) {
            false
        }
    }

    companion object {
        /** Whether Android has this service bound right now. */
        @Volatile var running = false

        const val TICK_MS = 1_000L
        const val DECIDE_MS = 250L
        const val SCAN_WINDOW_MS = 30_000L
        const val SCAN_FRESH_LIMIT = 5
        const val SCAN_SWITCH_LIMIT = 3
        const val SCAN_REFRESH_MS = 5 * 60_000L
        const val LOW_LATENCY_HOLD_MS = 10_000L
        const val START_MOVING_MS = 10_000L
        const val WALK_HOLD_MS = 5_000L
        const val WALK_STD = 0.8f
        private const val SENSOR_SAMPLES = 128
        private const val SENSOR_WINDOW_NS = 1_000_000_000L

        /** An answer younger than this still counts when a blocked app opens. */
        const val FRESH_MS = 5_000L
        const val RETRY_MS = 3_000L
        const val LOCKED_GAP_MS = 10_000L
        const val OPEN_GAP_MS = 60_000L
        const val IN_CALL = "android.telecom.InCallService"
    }
}

fun Context.mayUseBluetooth() = listOf(BLUETOOTH_SCAN, BLUETOOTH_CONNECT)
    .all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
