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

    /** Failed connection attempts since the last one that worked, per laptop address. */
    private val misses = HashMap<String, Int>()

    /** When the phone started listening, or null while it cannot. */
    private var listeningSince: Long? = null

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
        readings.clear()
        misses.clear()
    }

    fun heard(address: String, dbm: Int, now: Long) {
        readings.getOrPut(address, ::ArrayDeque).addLast(Reading(dbm, now))
    }

    fun tried(address: String, reached: Boolean) {
        if (listeningSince == null) return
        misses[address] = if (reached) 0 else (misses[address] ?: 0) + 1
    }

    /** Whether only a connection attempt can tell if this laptop is near. */
    fun needsTry(address: String) = canConnect(address) && !byStrength(address) && address !in readings

    /** One more failed attempt would show that this laptop is gone. */
    fun isInDoubt(address: String) = locked && misses[address] == 1

    /** The signal per laptop address that decisions are based on. */
    fun strengths(now: Long): Map<String, Int> =
        readings.mapValues { (address, all) -> level(address, now) ?: all.last().dbm }

    fun update(linked: Set<String>, now: Long): Boolean {
        val since = listeningSince ?: return locked
        readings.values.forEach { all -> all.removeAll { now - it.at > SILENT_MS } }
        readings.values.removeAll { it.isEmpty() }
        val shouldChange =
            if (locked) linked.all { isGone(it, now, listenedFor = now - since) }
            else linked.any { isNear(it, now) }
        if (shouldChange) locked = !locked
        return locked
    }

    private fun byStrength(address: String) = enterDbm != null && address in measured

    /** An unpaired laptop cannot be reached by a classic connection, so its signal is all we have. */
    private fun canConnect(address: String) = paired?.any { it.equals(address, ignoreCase = true) } != false

    private fun isNear(address: String, now: Long): Boolean {
        val enter = enterDbm
        if (!canConnect(address)) {
            if (enter == null || address !in measured) return address in readings
            return level(address, now)?.let { it >= enter } ?: false
        }
        if (enter == null || address !in measured) return address in readings || misses[address] == 0
        return level(address, now)?.let { it >= enter } ?: false
    }

    private fun isGone(address: String, now: Long, listenedFor: Long): Boolean {
        val enter = enterDbm
        if (!canConnect(address)) {
            if (address !in readings) return listenedFor >= SILENT_MS
            if (enter == null || address !in measured) return false
            return listenedFor >= LEAVE_MS && level(address, now)?.let { it < enter - EDGE_DB } ?: false
        }
        if (enter == null || address !in measured) {
            return address !in readings && (misses[address] ?: 0) >= MISSES_TO_LEAVE
        }
        if (address !in readings) return listenedFor >= SILENT_MS
        return listenedFor >= LEAVE_MS && level(address, now)?.let { it < enter - EDGE_DB } ?: false
    }

    /** The median reading over the time it takes to decide, or null without a recent one. */
    private fun level(address: String, now: Long): Int? {
        val window = if (locked) LEAVE_MS else ENTER_MS
        val recent = readings[address].orEmpty().filter { now - it.at <= window }.map { it.dbm }.sorted()
        return recent.getOrNull(recent.size / 2)
    }

    companion object {
        /** Unlocking takes a signal this much weaker than locking, so the edge does not flicker. */
        const val EDGE_DB = 6

        // Android listens for one second in every four, so each window spans at least one of those.
        private const val ENTER_MS = 5_000L
        private const val LEAVE_MS = 9_000L
        private const val SILENT_MS = 15_000L
        private const val MISSES_TO_LEAVE = 2
    }
}
