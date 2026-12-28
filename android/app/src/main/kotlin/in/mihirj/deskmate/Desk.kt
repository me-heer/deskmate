package `in`.mihirj.deskmate

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Whether the phone can look for laptops right now, and if not, why. */
enum class Ear { SERVICE_OFF, NOT_ALLOWED, BLUETOOTH_OFF, LISTENING }

data class DeskState(
    val laptops: List<Laptop> = emptyList(),
    val blocked: Set<String> = emptySet(),
    /** The weakest signal in dBm that locks, or null when being in Bluetooth range is enough. */
    val edge: Int? = Desk.TYPICAL - Desk.REACH,
    val locked: Boolean = false,
    /** Addresses of laptops whose signal strength this phone has been able to read. */
    val measured: Set<String> = emptySet(),
    val ear: Ear = Ear.SERVICE_OFF,
    /** Signal in dBm per laptop address, for linked laptops in earshot. */
    val signals: Map<String, Int> = emptyMap(),
    /** Addresses of linked laptops that answered the last connection attempt. */
    val reached: Set<String> = emptySet(),
    /** The app in front before the process last died, so a new service can cover it again. */
    val openApp: String? = null,
    /** Show the closing note the first time Home appears after setup. */
    val welcome: Boolean = false,
    val askedBattery: Boolean = false,
    val askedNotifications: Boolean = false,
) {
    /** The strongest signal, or null when there is none to read. */
    val signal: Int? get() = signals.values.maxOrNull()

    val canMeasure get() = laptops.any { it.address in measured }
}

/**
 * The app's one state, shared by the screens and [Guard], which run in the same process.
 * While locked, the app list and laptops can only get stricter. The distance stays adjustable,
 * because the desk is the only place to get it right.
 */
object Desk {
    /** The signal next to a laptop, as a guess until the user measures their own desk. */
    const val TYPICAL = -59

    /** How much weaker than at the desk the signal may get. Single readings jump by about this much. */
    const val REACH = 6

    private val defaults = setOf(
        "com.instagram.android", "com.instagram.barcelona", "com.instagram.lite",
        "com.facebook.katana", "com.facebook.lite", "com.twitter.android",
        "com.snapchat.android", "com.reddit.frontpage", "com.zhiliaoapp.musically",
    )

    private lateinit var prefs: SharedPreferences
    private var boot = 0
    private val _state = MutableStateFlow(DeskState())
    val state: StateFlow<DeskState> = _state.asStateFlow()

    @Volatile private var returnToApp = false

    @Synchronized
    fun load(context: Context) {
        if (::prefs.isInitialized) return
        val app = context.applicationContext
        prefs = app.getSharedPreferences("desk", Context.MODE_PRIVATE)
        boot = Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, 0)
        val savedBoot = prefs.getInt("boot", -1)
        val open = if (savedBoot == boot) prefs.getString("openApp", null) else null
        if (savedBoot != boot) prefs.edit {
            putInt("boot", boot)
            remove("openApp")
        }
        _state.value = DeskState(
            laptops = prefs.getStringSet("laptops", emptySet())!!.sorted().map {
                val address = it.substringBefore(' ')
                Laptop(address, laptopName(address, it.substringAfter(' ', "")))
            },
            blocked = prefs.getStringSet("blocked", null) ?: defaults,
            edge = prefs.getInt("edge", olderEdge()).takeIf { it != 0 },
            locked = prefs.getBoolean("locked", false),
            measured = prefs.getStringSet("measured", emptySet())!!,
            openApp = open,
            welcome = prefs.getBoolean("welcome", false),
            askedBattery = prefs.getBoolean("askedBattery", false),
            askedNotifications = prefs.getBoolean("askedNotifications", false),
        )
    }

    /** Version 2 stored one of three ranges and the signal at the desk. */
    private fun olderEdge(): Int {
        val desk = prefs.getInt("deskDbm", 0).takeIf { it != 0 } ?: TYPICAL
        return when (prefs.getString("range", null)) {
            "ANYWHERE" -> 0
            "ROOM" -> desk - 18
            else -> desk - REACH
        }
    }

    fun link(laptops: Collection<Laptop>) = save {
        it.copy(laptops = (it.laptops + laptops.map { laptop -> laptop.copy(name = laptop.displayName) }).distinctBy(Laptop::address))
    }

    /** Links the first laptop during setup, which also measures the desk and shows the closing note. */
    fun linkFromSetup(laptop: Laptop) {
        val first = _state.value.laptops.isEmpty()
        val named = laptop.copy(name = laptop.displayName)
        save { it.copy(laptops = (it.laptops + named).distinctBy(Laptop::address), welcome = it.welcome || first) }
        if (first) AutoMeasure.start()
    }

    /** Replaces a placeholder name once Discovery learns the laptop's real name. */
    fun rename(address: String, name: String) {
        val clean = laptopName(address, name)
        if (clean == UNKNOWN_LAPTOP) return
        if (_state.value.laptops.none { it.address.equals(address, true) && it.name != clean }) return
        save {
            it.copy(laptops = it.laptops.map { laptop ->
                if (laptop.address.equals(address, true)) laptop.copy(name = clean) else laptop
            })
        }
    }

    fun unlink(laptop: Laptop) = save { if (it.locked) it else it.copy(laptops = it.laptops - laptop) }

    fun setBlocked(app: String, on: Boolean) = save {
        when {
            on -> it.copy(blocked = it.blocked + app)
            it.locked -> it
            else -> it.copy(blocked = it.blocked - app)
        }
    }

    fun setEdge(dbm: Int?) = save { it.copy(edge = dbm) }

    /** Locks around the place where the signal is usually [dbm]. Very strong or weak spots are capped. */
    fun setDesk(dbm: Int) = setEdge(dbm.coerceIn(-75, -45) - REACH)

    fun setLocked(locked: Boolean) = save { it.copy(locked = locked) }

    fun seenWelcome() = save { it.copy(welcome = false) }

    fun markAskedBattery() = save { it.copy(askedBattery = true) }

    fun markAskedNotifications() = save { it.copy(askedNotifications = true) }

    fun setOpenApp(app: String?) {
        if (_state.value.openApp == app) return
        _state.update { it.copy(openApp = app) }
        prefs.edit {
            if (app == null) remove("openApp") else putString("openApp", app)
            putInt("boot", boot)
        }
    }

    /** Set when setup sends the user to Accessibility settings; consumed by [Guard]. */
    fun askReturn() { returnToApp = true }

    fun takeReturn(): Boolean {
        val asking = returnToApp
        returnToApp = false
        return asking
    }

    fun clearReturn() { returnToApp = false }

    fun hear(ear: Ear, signals: Map<String, Int>, reached: Set<String>) {
        _state.update { it.copy(ear = ear, signals = signals, reached = reached) }
        if (!_state.value.measured.containsAll(signals.keys)) save { it.copy(measured = it.measured + signals.keys) }
    }

    private fun save(change: (DeskState) -> DeskState) {
        _state.update(change)
        val saved = _state.value
        prefs.edit {
            putStringSet("laptops", saved.laptops.map { "${it.address} ${it.displayName}" }.toSet())
            putStringSet("blocked", saved.blocked)
            putInt("edge", saved.edge ?: 0)
            putBoolean("locked", saved.locked)
            putStringSet("measured", saved.measured)
            putBoolean("welcome", saved.welcome)
            putBoolean("askedBattery", saved.askedBattery)
            putBoolean("askedNotifications", saved.askedNotifications)
            putInt("boot", boot)
            if (saved.openApp == null) remove("openApp") else putString("openApp", saved.openApp)
        }
    }
}

/** Measures the desk in the background once, right after the first laptop is linked in setup. */
object AutoMeasure {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            val levels = ArrayList<Int>(10)
            repeat(10) {
                delay(1_000)
                Desk.state.value.signal?.let(levels::add)
            }
            if (levels.size >= 5) {
                val sorted = levels.sorted()
                Desk.setDesk(sorted[sorted.size / 2])
            }
        }
    }
}

/** Contains an unexpected exception at one Android entry point and logs it. */
internal fun safely(where: String, block: () -> Unit) {
    try {
        block()
    } catch (e: Exception) {
        Log.e("Deskmate", where, e)
    }
}
