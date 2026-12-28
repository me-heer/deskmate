package `in`.mihirj.deskmate

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import java.io.IOException
import java.util.UUID

/** A laptop the phone knows how to look for. It need not be paired in Android's Bluetooth settings. */
data class Laptop(val address: String, val name: String)

const val UNKNOWN_LAPTOP = "Laptop"

fun laptopName(address: String, name: String?): String =
    name?.trim()?.takeIf { it.isNotEmpty() && !it.equals(address, ignoreCase = true) } ?: UNKNOWN_LAPTOP

val Laptop.displayName: String get() = laptopName(address, name)

/** A Deskmate broadcast nearby, with the strongest signal it has sent recently. */
data class Nearby(val laptop: Laptop, val rssi: Int, val paired: Boolean)

/**
 * The linking rule: one computer nearby that is also paired with the phone is linked without
 * asking. Anything else needs a tap, so a colleague's laptop is never linked by accident.
 */
fun autoLink(found: List<Nearby>): Laptop? = found.singleOrNull()?.takeIf { it.paired }?.laptop

@SuppressLint("MissingPermission") // Callers check BLUETOOTH_CONNECT.
fun BluetoothAdapter.pairedLaptops(): List<Laptop> = bondedDevices.orEmpty()
    .filter { it.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.COMPUTER }
    .map { Laptop(it.address, laptopName(it.address, it.alias ?: it.name)) }
    .sortedBy { it.name.lowercase() }

@SuppressLint("MissingPermission") // Callers check BLUETOOTH_CONNECT.
fun BluetoothAdapter.bondedAddresses(): Set<String> = bondedDevices.orEmpty().map { it.address }.toSet()

/**
 * Whether a paired laptop is in Bluetooth range. Blocks for up to about 12 seconds.
 *
 * It asks for a service no laptop has, so nothing opens on the laptop. The attempt fails either
 * way, but only a laptop in range leaves a Bluetooth link behind, which Android keeps for a few
 * seconds.
 */
@SuppressLint("MissingPermission") // Callers check BLUETOOTH_CONNECT.
fun BluetoothAdapter.canReach(address: String): Boolean {
    val device = getRemoteDevice(address)
    try {
        device.createInsecureRfcommSocketToServiceRecord(NO_SUCH_SERVICE).use { it.connect() }
        return true
    } catch (_: IOException) {
        return device.hasLink()
    }
}

/** `isConnected` is a system API that apps may call but the SDK leaves out. */
private fun BluetoothDevice.hasLink(): Boolean = try {
    BluetoothDevice::class.java.getMethod("isConnected").invoke(this) as Boolean
} catch (_: ReflectiveOperationException) {
    false
}

private val NO_SUCH_SERVICE = UUID.fromString("DE5C3A7E-6B1D-4F0A-9C27-51E800000000")
private val NAME_CHARACTERISTIC = UUID.fromString("DE5C3A7E-6B1D-4F0C-9C27-000000000000")
private const val DISCOVERY_RETRY_MS = 3_000L

/**
 * Finds every Deskmate broadcast nearby, including unpaired computers, and reads their Name
 * characteristic over a short GATT connection. Nothing is paired or written.
 */
@SuppressLint("MissingPermission") // start() checks BLUETOOTH_SCAN and CONNECT first.
class Discovery(private val context: Context, private val onChange: (List<Nearby>) -> Unit) {
    private class Entry(
        val address: String,
        val rssi: Int,
        val paired: Boolean,
        var name: String?,
        val seenAt: Long,
        val firstAt: Long,
    )

    private val handler = Handler(Looper.getMainLooper())
    private val found = HashMap<String, Entry>()
    private val names = HashMap<String, String>()
    private val nameDone = HashSet<String>()
    private val requested = HashSet<String>()
    private val gatts = HashMap<String, BluetoothGatt>()
    private val gattAddress = HashMap<BluetoothGatt, String>()
    private var scanning = false
    private var wanted = false

    private val adapter: BluetoothAdapter?
        get() = context.getSystemService(BluetoothManager::class.java)?.adapter

    private val scan = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            safely("discovery scan") {
                val record = result.scanRecord ?: return@safely
                val address = Beacon.addressIn(record) ?: return@safely
                if (result.rssi >= 0) return@safely
                val sender = result.device ?: return@safely
                val now = SystemClock.elapsedRealtime()
                val previous = found[address]
                val bonded = bondedDevice(address)
                val paired = bonded != null
                val bondedName = bonded?.let(::deviceName)?.let { laptopName(address, it) }
                val known = names[address] ?: bondedName?.takeUnless { it == UNKNOWN_LAPTOP }
                if (known != null) Desk.rename(address, known)
                val name = known ?: if (paired) UNKNOWN_LAPTOP else null
                found[address] = Entry(address, result.rssi, paired, name, now, previous?.firstAt ?: now)
                if (previous == null && !paired && known == null) {
                    handler.postDelayed({ safely("discovery name wait") { emit() } }, NAME_WAIT_MS)
                }
                if (!paired && known == null && address !in nameDone) requestName(sender, address)
                emit()
            }
        }

        override fun onScanFailed(errorCode: Int) {
            safely("discovery scan failed") {
                scanning = false
                retryLater()
            }
        }
    }

    private val sweep = object : Runnable {
        override fun run() {
            safely("discovery sweep") {
                if (!scanning) return@safely
                val now = SystemClock.elapsedRealtime()
                val it = found.entries.iterator()
                var changed = false
                while (it.hasNext()) {
                    if (now - it.next().value.seenAt > STALE_MS) {
                        it.remove()
                        changed = true
                    }
                }
                if (changed) emit()
            }
            if (scanning && wanted) handler.postDelayed(this, 1_000)
        }
    }

    private val retry = Runnable {
        safely("discovery retry") {
            if (wanted) startScan()
        }
    }

    fun start() {
        wanted = true
        if (scanning) return
        found.clear()
        names.clear()
        nameDone.clear()
        startScan()
    }

    private fun startScan() {
        if (!wanted || scanning) return
        val radio = adapter ?: return
        val enabled = try { radio.isEnabled } catch (_: SecurityException) { false }
        if (!enabled || !context.mayUseBluetooth()) return
        val scanner = try { radio.bluetoothLeScanner } catch (_: SecurityException) { null } ?: return
        scanning = true
        try {
            scanner.startScan(
                listOf(Beacon.filter),
                ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),
                scan,
            )
            handler.removeCallbacks(sweep)
            handler.postDelayed(sweep, 1_000)
        } catch (_: SecurityException) {
            scanning = false
            retryLater()
        } catch (_: IllegalStateException) {
            scanning = false
            retryLater()
        }
    }

    private fun retryLater() {
        if (!wanted) return
        handler.removeCallbacks(retry)
        handler.postDelayed(retry, DISCOVERY_RETRY_MS)
    }

    fun stop() {
        wanted = false
        handler.removeCallbacksAndMessages(null)
        val wasScanning = scanning
        scanning = false
        if (wasScanning) try {
            adapter?.bluetoothLeScanner?.stopScan(scan)
        } catch (_: SecurityException) {
        } catch (_: IllegalStateException) {
        }
        val open = gatts.values.toList()
        gatts.clear()
        gattAddress.clear()
        requested.clear()
        open.forEach(::close)
        nameDone.clear()
        found.clear()
        names.clear()
        emit()
    }

    @SuppressLint("MissingPermission")
    private fun bondedDevice(address: String): BluetoothDevice? = try {
        adapter?.bondedDevices?.firstOrNull { it.address.equals(address, ignoreCase = true) }
    } catch (_: SecurityException) {
        null
    }

    @SuppressLint("MissingPermission")
    private fun deviceName(device: BluetoothDevice): String? = try {
        device.alias ?: device.name
    } catch (_: SecurityException) {
        null
    }

    private fun emit() {
        val now = SystemClock.elapsedRealtime()
        val list = found.values.mapNotNull { entry ->
            val name = entry.name ?: UNKNOWN_LAPTOP.takeIf { now - entry.firstAt >= NAME_WAIT_MS } ?: return@mapNotNull null
            Nearby(Laptop(entry.address, name), entry.rssi, entry.paired)
        }.sortedByDescending { it.rssi }
        onChange(list)
    }

    private fun updateName(address: String, name: String) {
        val clean = laptopName(address, name)
        if (clean == UNKNOWN_LAPTOP) return
        names[address] = clean
        Desk.rename(address, clean)
        val entry = found[address] ?: return
        entry.name = clean
        emit()
    }

    @SuppressLint("MissingPermission")
    private fun requestName(device: BluetoothDevice, address: String) {
        if (address in nameDone || !requested.add(address)) return
        val gatt = try {
            device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IllegalStateException) {
            null
        }
        if (gatt == null) {
            requested.remove(address)
            nameDone.add(address)
            return
        }
        gatts[address] = gatt
        gattAddress[gatt] = address
        handler.postDelayed({
            if (requested.contains(address)) gatts[address]?.let(::finishNow)
        }, 8_000)
    }

    private val callback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            safely("discovery gatt") {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    val started = try {
                        gatt.discoverServices()
                    } catch (_: SecurityException) {
                        false
                    } catch (_: IllegalStateException) {
                        false
                    }
                    if (!started) finishLater(gatt)
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    finishLater(gatt)
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            safely("discovery gatt") {
                var started = false
                try {
                    val characteristic = gatt.services.asSequence()
                        .mapNotNull { it.getCharacteristic(NAME_CHARACTERISTIC) }
                        .firstOrNull()
                    if (status == BluetoothGatt.GATT_SUCCESS && characteristic != null &&
                        gatt.readCharacteristic(characteristic)
                    ) started = true
                } catch (_: SecurityException) {
                } catch (_: IllegalStateException) {
                }
                if (!started) finishLater(gatt)
            }
        }

        override fun onCharacteristicRead(
            gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray, status: Int,
        ) {
            safely("discovery gatt") {
                handler.post {
                    safely("discovery gatt") {
                        val address = gattAddress[gatt] ?: return@safely
                        if (status == BluetoothGatt.GATT_SUCCESS) {
                            val name = String(value, Charsets.UTF_8).trim()
                            if (name.isNotEmpty()) updateName(address, name)
                        }
                        finishNow(gatt)
                    }
                }
            }
        }
    }

    private fun finishLater(gatt: BluetoothGatt) {
        handler.post {
            safely("discovery gatt") { finishNow(gatt) }
        }
    }

    private fun finishNow(gatt: BluetoothGatt) {
        val address = gattAddress.remove(gatt) ?: return
        requested.remove(address)
        gatts.remove(address)
        nameDone.add(address)
        close(gatt)
    }

    private fun close(gatt: BluetoothGatt) {
        try {
            gatt.disconnect()
        } catch (_: SecurityException) {
        } catch (_: IllegalStateException) {
        }
        try {
            gatt.close()
        } catch (_: SecurityException) {
        } catch (_: IllegalStateException) {
        }
    }

    private companion object {
        const val STALE_MS = 6_000L
        const val NAME_WAIT_MS = 3_000L
    }
}

/** Runs [Discovery] while [active] and the screen is in front. */
@Composable
fun rememberNearby(active: Boolean): List<Nearby> {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var resumed by remember { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val list = remember { mutableStateListOf<Nearby>() }
    DisposableEffect(active, resumed, context) {
        if (!active || !resumed) {
            list.clear()
            return@DisposableEffect onDispose {}
        }
        val discovery = Discovery(context) { found ->
            list.clear()
            list.addAll(found)
        }
        discovery.start()
        onDispose {
            discovery.stop()
            list.clear()
        }
    }
    return list
}

/** Whether Bluetooth is currently on, refreshed while composed. */
@Composable
fun rememberBluetoothOn(): Boolean {
    val context = LocalContext.current
    val adapter = remember(context) { context.getSystemService(BluetoothManager::class.java)?.adapter }
    fun now(): Boolean = try {
        adapter?.isEnabled == true
    } catch (_: SecurityException) {
        false
    }
    var on by remember { mutableStateOf(now()) }
    LaunchedEffect(adapter) {
        while (true) {
            on = now()
            delay(500)
        }
    }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) = safely("bluetooth state") { on = now() }
        }
        try {
            context.registerReceiver(
                receiver,
                IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
                Context.RECEIVER_NOT_EXPORTED,
            )
        } catch (_: SecurityException) {
        }
        onDispose {
            try {
                context.unregisterReceiver(receiver)
            } catch (_: IllegalArgumentException) {
            }
        }
    }
    return on
}
