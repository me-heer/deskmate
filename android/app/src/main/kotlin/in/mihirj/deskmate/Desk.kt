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
    /** Wall-clock start of the first-day editing phase, or a non-positive value when none. */
    val phaseStart: Long? = null,
    /** True when the reach was set by walking the room. */
    val roomReach: Boolean = false,
    /** Signals as medians over the last 3 seconds, per laptop address. */
    val recentSignals: Map<String, Int> = emptyMap(),
    /** True when the phone has listened long enough with no reading from any linked laptop. */
    val notHeard: Boolean = false,
    /** Address of a paired measured laptop whose Bluetooth answered but whose Deskmate signal is missing. */
    val stopped: String? = null,
) {
    /** The strongest signal, or null when there is none to read. */
    val signal: Int? get() = signals.values.maxOrNull()

    val recentSignal: Int? get() = recentSignals.values.maxOrNull()

    val canMeasure get() = laptops.any { it.address in measured }

    /** True during the first 24 hours after setup, unless the clock is earlier than the start. */
    fun inTrial(now: Long = System.currentTimeMillis()): Boolean {
        val start = phaseStart ?: return false
        return start > 0 && now >= start && now < start + Desk.PHASE_MS
    }

    /** Apps can be edited away from the desk, or anywhere during the first-day phase. */
    fun canEditApps(now: Long = System.currentTimeMillis()): Boolean = !locked || inTrial(now)
}

/**
 * The app's one state, shared by the screens and [Guard], which run in the same process.
 * While locked, the app list is frozen and laptops can only get stricter. The distance stays
 * adjustable, because the desk is the only place to get it right.
 */
object Desk {
    /** The signal next to a laptop, as a guess until the user measures their own desk. */
    const val TYPICAL = -59

    /** How much weaker than at the desk the signal may get. Single readings jump by about this much. */
    const val REACH = 6

    /** How long the app list can be edited anywhere after setup. */
    const val PHASE_MS = 24 * 60 * 60 * 1000L

    private const val NO_PHASE = -1L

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
        val laptops = prefs.getStringSet("laptops", emptySet())!!.sorted().map {
            val address = it.substringBefore(' ')
            Laptop(address, laptopName(address, it.substringAfter(' ', "")))
        }
        val savedPhase = if (prefs.contains("phaseStart")) prefs.getLong("phaseStart", 0L) else null
        _state.value = DeskState(
            laptops = laptops,
            blocked = prefs.getStringSet("blocked", null) ?: defaults,
            edge = prefs.getInt("edge", olderEdge()).takeIf { it != 0 },
            locked = prefs.getBoolean("locked", false),
            measured = prefs.getStringSet("measured", emptySet())!!,
            openApp = open,
            welcome = prefs.getBoolean("welcome", false),
            askedBattery = prefs.getBoolean("askedBattery", false),
            askedNotifications = prefs.getBoolean("askedNotifications", false),
            phaseStart = when {
                savedPhase != null -> savedPhase
                laptops.isNotEmpty() -> NO_PHASE
                else -> null
            },
            roomReach = prefs.getBoolean("roomReach", false),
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
        val now = System.currentTimeMillis()
        save {
            it.copy(
                laptops = (it.laptops + named).distinctBy(Laptop::address),
                welcome = it.welcome || first,
                phaseStart = if (first) it.phaseStart ?: now else it.phaseStart,
            )
        }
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

    // Unlinking keeps its own locked guard; only the app list has a phase exception.

    fun setBlocked(app: String, on: Boolean, now: Long = System.currentTimeMillis()) = save {
        when {
            !it.canEditApps(now) -> it
            on -> it.copy(blocked = it.blocked + app)
            else -> it.copy(blocked = it.blocked - app)
        }
    }

    fun setEdge(dbm: Int?) = save { it.copy(edge = dbm, roomReach = false) }

    /**
     * Sets the reach from a room walk: the weaker of the weakest median and the strongest median
     * minus 6 dB, within -90..-51. Needs at least 15 medians.
     */
    fun setRoomEdge(levels: List<Int>): Boolean {
        if (levels.size < 15) return false
        val edge = minOf(levels.min(), levels.max() - REACH).coerceIn(-90, -51)
        save { it.copy(edge = edge, roomReach = true) }
        return true
    }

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

    fun hear(
        ear: Ear,
        signals: Map<String, Int>,
        reached: Set<String>,
        recent: Map<String, Int> = signals,
        notHeard: Boolean = false,
        stopped: String? = null,
    ) {
        _state.update {
            it.copy(
                ear = ear,
                signals = signals,
                recentSignals = recent,
                reached = reached,
                notHeard = notHeard,
                stopped = stopped,
            )
        }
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
            putBoolean("roomReach", saved.roomReach)
            if (saved.phaseStart == null) remove("phaseStart") else putLong("phaseStart", saved.phaseStart)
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
