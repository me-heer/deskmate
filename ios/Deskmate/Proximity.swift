import CoreBluetooth

/// Decides whether the phone is near a linked computer. Times are seconds on a clock that keeps
/// counting while the phone sleeps.
///
/// Single readings jump by 10 dB or more while nothing moves, so decisions use the median of the last
/// few seconds. Unlocking needs proof of leaving: a weak signal, or silence. When Bluetooth is off,
/// nothing changes.
///
/// `Proximity.kt` in the Android app makes the same decisions from the same numbers.
struct Proximity {
    /// Unlocking takes a signal this much weaker than locking, so the lock does not flicker.
    static let margin = 6

    // A computer sends a heartbeat every 2 seconds.
    private static let enterWindow = 5.0
    private static let leaveWindow = 9.0
    private static let silence = 15.0

    private(set) var locked: Bool

    /// The weakest signal in dBm that locks, or nil when being in Bluetooth range is enough.
    var edge: Int?

    private var readings: [CBUUID: [(dbm: Int, time: TimeInterval)]] = [:]

    /// When the phone started listening, or nil while it cannot.
    private var listeningSince: TimeInterval?

    /// When iOS last let the app run after a pause. Silence before that proves nothing, because a
    /// suspended app hears nothing.
    private var awakeSince = 0.0
    private var lastUpdate = 0.0

    init(locked: Bool) { self.locked = locked }

    /// Starts listening at `since`, or stops when it is nil.
    mutating func listen(since: TimeInterval?) {
        listeningSince = since
        readings = [:]
    }

    mutating func heard(_ computer: CBUUID, dbm: Int, at now: TimeInterval) {
        guard listeningSince != nil else { return }
        readings[computer, default: []].append((dbm, now))
    }

    /// Call this about once a second. Returns whether the apps are locked.
    @discardableResult
    mutating func update(linked: Set<CBUUID>, at now: TimeInterval) -> Bool {
        if now - lastUpdate > Self.enterWindow { awakeSince = now }
        lastUpdate = now
        guard let listeningSince else { return locked }
        readings = readings.mapValues { $0.filter { now - $0.time <= Self.silence } }.filter { !$0.value.isEmpty }
        let change =
            locked
            ? linked.allSatisfy { isGone($0, at: now, since: listeningSince) }
            : linked.contains { isNear($0, at: now) }
        if change { locked.toggle() }
        return locked
    }

    /// The signal that decisions about this computer are based on, or nil when it is silent.
    func signal(of computer: CBUUID, at now: TimeInterval) -> Int? {
        median(computer, at: now) ?? readings[computer]?.last?.dbm
    }

    private func isNear(_ computer: CBUUID, at now: TimeInterval) -> Bool {
        guard let edge else { return readings[computer] != nil }
        return median(computer, at: now).map { $0 >= edge } ?? false
    }

    private func isGone(_ computer: CBUUID, at now: TimeInterval, since: TimeInterval) -> Bool {
        guard readings[computer] != nil else { return now - max(since, awakeSince) >= Self.silence }
        guard let edge, now - since >= Self.leaveWindow else { return false }
        return median(computer, at: now).map { $0 < edge - Self.margin } ?? false
    }

    /// The median reading over the time it takes to decide, or nil without a recent one.
    private func median(_ computer: CBUUID, at now: TimeInterval) -> Int? {
        let window = locked ? Self.leaveWindow : Self.enterWindow
        let recent = (readings[computer] ?? []).filter { now - $0.time <= window }.map(\.dbm).sorted()
        return recent.isEmpty ? nil : recent[recent.count / 2]
    }
}
