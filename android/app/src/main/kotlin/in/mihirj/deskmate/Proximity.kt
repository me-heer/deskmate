package `in`.mihirj.deskmate

/**
 * Decides whether the phone is near a linked laptop. Times are milliseconds on a monotonic clock.
 *
 * There are two kinds of evidence. The signal from a Mac running Deskmate has a strength, which
 * gives a rough distance. A connection attempt works with any paired laptop, but only tells whether
 * it is in Bluetooth range.
 *
 * Single readings jump by 10 dB or more while nothing moves, so decisions use the median of the last
 * few seconds. Unlocking needs proof of leaving. When the phone cannot listen (Bluetooth or the
 * screen is off), nothing changes.
 */
class Proximity(locked: Boolean) {
    private class Reading(val dbm: Int, val at: Long)

    private val readings = HashMap<String, ArrayDeque<Reading>>()

    /** Raw recent readings, kept apart so lock decisions do not trim the room measurement. */
    private val samples = HashMap<String, ArrayDeque<Reading>>()

    /** Failed connection attempts since the last one that worked, per laptop address. */
    private val misses = HashMap<String, Int>()

    /** When a connection attempt last reached each laptop, cleared when its signal is heard. */
    private val reachedAt = HashMap<String, Long>()

    /** When the phone started listening, or null while it cannot. */
    private var listeningSince: Long? = null

    /** When the low-latency scan started, or null when it is not running. */
    private var lowLatencySince: Long? = null

    /** The weakest signal that locks, or null when being in Bluetooth range is enough. */
    var enterDbm: Int? = null

    /** Laptops whose Deskmate signal this phone has heard before. */
    var measured = emptySet<String>()

    /** Addresses paired with the phone in Android's Bluetooth settings, or null when unknown. */
    var paired: Set<String>? = null

    var locked = locked
        private set

    /** Laptops that answered the last connection attempt. */
    val reached: Set<String> get() = misses.filterValues { it == 0 }.keys.toSet()

    /** Starts listening at [since], or stops when it is null. */
    fun listen(since: Long?) {
        listeningSince = since
        lowLatencySince = null
        readings.clear()
        samples.clear()
        misses.clear()
        reachedAt.clear()
    }

    fun heard(address: String, dbm: Int, now: Long) {
        readings.getOrPut(address, ::ArrayDeque).addLast(Reading(dbm, now))
        samples.getOrPut(address, ::ArrayDeque).addLast(Reading(dbm, now))
        reachedAt.keys.removeAll { it.equals(address, ignoreCase = true) }
    }

    fun tried(address: String, reached: Boolean, now: Long) {
        if (listeningSince == null) return
        misses[address] = if (reached) 0 else (misses[address] ?: 0) + 1
        if (reached) reachedAt[address] = now
    }

    /** True when no linked laptop has a recent signal reading. */
    fun hasReading(linked: Set<String>, now: Long): Boolean =
        readings.any { (address, all) ->
            linked.any { it.equals(address, ignoreCase = true) } &&
                all.any { now - it.at <= SILENT_MS }
        }

    /**
     * True when a classic attempt reached a measured laptop within the last [STOPPED_MS] and its
     * Deskmate signal has not been heard since. Reach "Anywhere" uses the answer itself to lock.
     */
    fun stopped(address: String, now: Long): Boolean {
        if (enterDbm == null || address !in measured) return false
        val at = reachedAt.entries.firstOrNull { it.key.equals(address, ignoreCase = true) }?.value
            ?: return false
        return now - at in 0..STOPPED_MS
    }

    /** Whether only a connection attempt can tell if this laptop is near. */
    fun needsTry(address: String) = canConnect(address) && !byStrength(address) && address !in readings

    /** One more failed attempt would show that this laptop is gone. */
    fun isInDoubt(address: String) = locked && misses[address] == 1

    /** The signal per laptop address that decisions are based on. */
    fun strengths(now: Long): Map<String, Int> =
        readings.mapValues { (address, all) -> level(address, now) ?: all.last().dbm }

    /**
     * The median per laptop over the last [window], for the room walk. When a laptop sends at
     * least three readings in that window, it needs at least three there; a slower one needs one.
     */
    fun recent(now: Long, window: Long = RECENT_MS): Map<String, Int> {
        val result = HashMap<String, Int>()
        for ((address, queue) in samples) {
            val items = queue.toList()
            val recent = items.filter { now - it.at <= window }.map { it.dbm }.sorted()
            if (recent.isEmpty()) continue
            if (sentOften(items, window) && recent.size < 3) continue
            result[address] = recent[recent.size / 2]
        }
        return result
    }

    private fun sentOften(items: List<Reading>, window: Long): Boolean {
        var start = 0
        for (end in items.indices) {
            while (items[end].at - items[start].at > window) start++
            if (end - start + 1 >= 3) return true
        }
        return false
    }

    fun update(
        linked: Set<String>,
        now: Long,
        moving: Boolean = false,
        lowLatency: Boolean = false,
    ): Boolean {
        if (lowLatency) {
            if (lowLatencySince == null) lowLatencySince = now
        } else {
            lowLatencySince = null
        }
        val since = listeningSince ?: return locked
        readings.values.forEach { all -> all.removeAll { now - it.at > SILENT_MS } }
        readings.values.removeAll { it.isEmpty() }
        samples.values.forEach { all -> all.removeAll { now - it.at > SILENT_MS } }
        samples.values.removeAll { it.isEmpty() }
        val window =
            if (locked) goneWindow(linked, now, since, moving)
            else nearWindow(linked, now, moving)
        if (window != null) {
            locked = !locked
            readings.values.forEach { all -> all.removeAll { now - it.at > window } }
            readings.values.removeAll { it.isEmpty() }
        }
        return locked
    }

    private fun byStrength(address: String) = enterDbm != null && address in measured

    /** An unpaired laptop cannot be reached by a classic connection, so its signal is all we have. */
    private fun canConnect(address: String) = paired?.any { it.equals(address, ignoreCase = true) } != false

    private fun nearWindow(linked: Set<String>, now: Long, moving: Boolean): Long? {
        for (address in linked) {
            standardNearWindow(address, now)?.let { return it }
        }
        if (!moving) return null
        var longer = false
        for (address in linked) {
            when (fastLockWindow(address, now)) {
                FAST_LOCK_SHORT_MS -> return FAST_LOCK_SHORT_MS
                FAST_LOCK_LONG_MS -> longer = true
            }
        }
        return if (longer) FAST_LOCK_LONG_MS else null
    }

    private fun goneWindow(
        linked: Set<String>,
        now: Long,
        since: Long,
        moving: Boolean,
    ): Long? {
        if (linked.isEmpty()) return LEAVE_MS
        val windows = linked.map { address ->
            standardGoneWindow(address, now, since)
                ?: if (moving) fastGoneWindow(address, now, since) else null
        }
        if (windows.any { it == null }) return null
        return windows.filterNotNull().maxOrNull()
    }

    private fun standardNearWindow(address: String, now: Long): Long? {
        val enter = enterDbm
        if (!canConnect(address)) {
            if (enter == null || address !in measured) {
                return SILENT_MS.takeIf { address in readings }
            }
            return ENTER_MS.takeIf { level(address, now)?.let { it >= enter } == true }
        }
        if (enter == null || address !in measured) {
            if (address in readings) return SILENT_MS
            return ENTER_MS.takeIf { misses[address] == 0 }
        }
        return ENTER_MS.takeIf { level(address, now)?.let { it >= enter } == true }
    }

    private fun standardGoneWindow(address: String, now: Long, since: Long): Long? {
        val listenedFor = now - since
        val enter = enterDbm
        if (!canConnect(address)) {
            if (address !in readings) return SILENT_MS.takeIf { listenedFor >= SILENT_MS }
            if (enter == null || address !in measured) return null
            return LEAVE_MS.takeIf {
                listenedFor >= LEAVE_MS && level(address, now)?.let { it < enter - EDGE_DB } == true
            }
        }
        if (enter == null || address !in measured) {
            return LEAVE_MS.takeIf { address !in readings && (misses[address] ?: 0) >= MISSES_TO_LEAVE }
        }
        if (address !in readings) return SILENT_MS.takeIf { listenedFor >= SILENT_MS }
        return LEAVE_MS.takeIf {
            listenedFor >= LEAVE_MS && level(address, now)?.let { it < enter - EDGE_DB } == true
        }
    }

    private fun fastLockWindow(address: String, now: Long): Long? {
        if (!byStrength(address)) return null
        val enter = enterDbm!!
        val short = median(address, now, FAST_LOCK_SHORT_MS, FAST_READINGS)
        if (short != null && short >= enter + FAST_LOCK_DB) return FAST_LOCK_SHORT_MS
        val long = median(address, now, FAST_LOCK_LONG_MS, FAST_READINGS)
        if (long != null && long >= enter) return FAST_LOCK_LONG_MS
        return null
    }

    private fun fastGoneWindow(address: String, now: Long, since: Long): Long? {
        if (byStrength(address)) {
            val leaving = enterDbm!! - EDGE_DB
            val short = median(address, now, FAST_LEAVE_SHORT_MS, FAST_READINGS)
            if (short != null && short <= leaving - EDGE_DB) return FAST_LEAVE_SHORT_MS
            val long = median(address, now, FAST_LEAVE_LONG_MS, FAST_READINGS)
            if (long != null && long < leaving) return FAST_LEAVE_LONG_MS
        }
        if (silentGone(address, now, since)) return FAST_SILENCE_MS
        return null
    }

    private fun silentGone(address: String, now: Long, since: Long): Boolean {
        if (canConnect(address) && !byStrength(address)) return false
        val low = lowLatencySince ?: return false
        if (now - low < FAST_SILENCE_MS) return false
        val all = readings[address]
        val silent = if (all.isNullOrEmpty()) now - since else now - all.last().at
        return silent >= FAST_SILENCE_MS
    }

    /** The median reading over [window], or null with fewer than [minimum] readings. */
    private fun median(address: String, now: Long, window: Long, minimum: Int = 1): Int? {
        val all = readings[address] ?: return null
        val recent = all.filter { now - it.at <= window }.map { it.dbm }.sorted()
        if (recent.size < minimum) return null
        return recent.getOrNull(recent.size / 2)
    }

    private fun level(address: String, now: Long): Int? =
        median(address, now, if (locked) LEAVE_MS else ENTER_MS)

    companion object {
        /** Unlocking takes a signal this much weaker than locking, so the edge does not flicker. */
        const val EDGE_DB = 6

        /** How long the phone listens before saying it cannot hear a linked laptop. */
        const val NOT_HEARD_MS = 8_000L

        /** How long one answered connection attempt can show that the laptop app is stopped. */
        const val STOPPED_MS = 30_000L

        // Android listens for one second in every four, so each window spans at least one of those.
        private const val ENTER_MS = 5_000L
        private const val LEAVE_MS = 9_000L
        private const val SILENT_MS = 15_000L
        private const val MISSES_TO_LEAVE = 2

        private const val FAST_READINGS = 4
        private const val FAST_LOCK_DB = 4
        private const val FAST_LOCK_SHORT_MS = 1_200L
        private const val FAST_LOCK_LONG_MS = 3_000L
        private const val FAST_LEAVE_SHORT_MS = 2_500L
        private const val FAST_LEAVE_LONG_MS = 6_000L
        private const val FAST_SILENCE_MS = 4_000L
        private const val RECENT_MS = 3_000L
    }
}
