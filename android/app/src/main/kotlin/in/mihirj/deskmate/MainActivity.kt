package `in`.mihirj.deskmate

import android.Manifest.permission.BLUETOOTH_CONNECT
import android.Manifest.permission.BLUETOOTH_SCAN
import android.Manifest.permission.POST_NOTIFICATIONS
import android.bluetooth.BluetoothManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private var allowed by mutableStateOf(false)
    private var paired by mutableStateOf(emptyList<Laptop>())
    private var guarding by mutableStateOf(false)
    private var promptTick by mutableIntStateOf(0)

    private val permissions = arrayOf(BLUETOOTH_SCAN, BLUETOOTH_CONNECT)

    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        allowed = mayUseBluetooth()
        // After two refusals Android stops showing the question, so send them to where it can be changed.
        if (!allowed && !shouldShowRequestPermissionRationale(BLUETOOTH_SCAN)) openAppInfo()
    }

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        promptTick++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Type.load(this)
        Desk.load(this)
        safely("schedule") { Check.schedule(this) }
        allowed = mayUseBluetooth()
        var initialGuard = false
        safely("service state") { initialGuard = Check.serviceOn(this) }
        guarding = initialGuard
        if (allowed) paired = readPaired()
        setContent {
            val desk by Desk.state.collectAsState()
            val context = LocalContext.current
            val bluetoothOn = rememberBluetoothOn()
            var backFromAccessibility by rememberSaveable { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    while (true) {
                        safely("poll") {
                            allowed = mayUseBluetooth()
                            guarding = Check.serviceOn(context)
                            paired = if (allowed) readPaired() else emptyList()
                        }
                        delay(750)
                    }
                }
            }
            val setupDone = desk.laptops.isNotEmpty()
            val step = when {
                setupDone -> Step.DONE
                !allowed -> Step.MEET
                !guarding -> Step.SIT
                else -> Step.DESK
            }
            val listening = step == Step.DESK && allowed && bluetoothOn
            val nearby = rememberNearby(active = listening)
            var listenReady by remember { mutableStateOf(false) }
            LaunchedEffect(listening) {
                listenReady = false
                if (!listening) return@LaunchedEffect
                delay(3_000)
                listenReady = true
            }
            LaunchedEffect(listening, listenReady, nearby.toList(), desk.laptops) {
                if (listening && listenReady && desk.laptops.isEmpty()) {
                    autoLink(nearby.toList())?.let { Desk.linkFromSetup(it) }
                }
            }
            LaunchedEffect(guarding, step) {
                if (!setupDone && guarding && !Desk.state.value.askedBattery) {
                    Desk.markAskedBattery()
                    requestBatteryExemption()
                }
            }
            LaunchedEffect(step, promptTick, context) {
                if (step != Step.DONE) return@LaunchedEffect
                if (!Desk.state.value.askedNotifications) {
                    val granted = context.checkSelfPermission(POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                    Desk.markAskedNotifications()
                    if (!granted) {
                        askNotifications.launch(POST_NOTIFICATIONS)
                        return@LaunchedEffect
                    }
                }
                if (!Desk.state.value.askedBattery) {
                    Desk.markAskedBattery()
                    requestBatteryExemption()
                }
            }
            if (step == Step.DONE) {
                HomeScreen(
                    desk, guarding,
                    onOpenBluetooth = {
                        if (!allowed) ask.launch(permissions) else openBluetooth()
                    },
                    onOpenAccessibility = { openAccessibility() },
                )
            } else {
                SetupScreen(
                    step, desk, nearby, paired, bluetoothOn,
                    showRestrictedHelp = backFromAccessibility,
                    onAllow = { ask.launch(permissions) },
                    onOpenAccessibility = {
                        backFromAccessibility = true
                        openAccessibility()
                    },
                    onOpenAppInfo = ::openAppInfo,
                    onOpenDownloads = { context.openDownloads() },
                    onLink = { Desk.linkFromSetup(it) },
                    onOpenBluetooth = ::openBluetooth,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        Desk.clearReturn()
        allowed = mayUseBluetooth()
        var initialGuard = false
        safely("service state") { initialGuard = Check.serviceOn(this) }
        guarding = initialGuard
        if (allowed) paired = readPaired()
        if (guarding) safely("clear") { Check.clear(this) }
    }

    private fun requestBatteryExemption() {
        val pm = getSystemService(PowerManager::class.java)
        val ignoring = try {
            pm?.isIgnoringBatteryOptimizations(packageName) == true
        } catch (_: SecurityException) {
            false
        }
        if (!ignoring) try {
            startActivity(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName"),
                ),
            )
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
    }

    private fun readPaired(): List<Laptop> = try {
        getSystemService(BluetoothManager::class.java)?.adapter?.pairedLaptops().orEmpty()
    } catch (_: SecurityException) {
        emptyList()
    }

    private fun openBluetooth() {
        try {
            startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
    }

    private fun openAppInfo() {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
    }

    private fun openAccessibility() {
        Desk.askReturn()
        try {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
    }
}
