import CoreBluetooth

/// Decides whether the phone is near a linked computer. Times are seconds on a clock that keeps
/// counting while the phone sleeps.
///
/// Single readings jump by 10 dB or more while nothing moves, so decisions use the median of the last
/// few seconds. Unlocking needs proof of leaving: a weak signal, or silence. When Bluetooth is off,
/// nothing changes. While moving, shorter windows decide sooner, following `Proximity.kt` in the
/// Android app.
struct Proximity {
    /// Unlocking takes a signal this much weaker than locking, so the lock does not flicker.
    static let margin = 6

    // A computer sends a heartbeat every 2 seconds.
    private static let enterWindow = 5.0
    private static let leaveWindow = 9.0
    private static let silence = 15.0

    private static let fastReadings = 4
    private static let fastLockDb = 4
    private static let fastLockShort = 1.2
    private static let fastLockLong = 3.0
    private static let fastLeaveShort = 2.5
    private static let fastLeaveLong = 6.0
    private static let fastSilence = 4.0
    /// How long the app must be awake and listening before silence can be shown on Home.
    private static let signalWait = 8.0
    /// Updates arrive at least once a second while the app runs; a longer gap means it was paused.
    private static let fastReadGap = 1.5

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

    /// When fast RSSI requests to connected linked computers started. Fast silence needs requests
    /// throughout the whole four seconds, so it resets when polling stops or the app pauses.
    private var readingSince: TimeInterval?

    init(locked: Bool) { self.locked = locked }

    /// Starts listening at `since`, or stops when it is nil.
    mutating func listen(since: TimeInterval?) {
        listeningSince = since
        readings = [:]
        readingSince = nil
    }

    mutating func heard(_ computer: CBUUID, dbm: Int, at now: TimeInterval) {
        guard listeningSince != nil else { return }
        readings[computer, default: []].append((dbm, now))
    }

    /// Call about once a second, and also when readings arrive. `moving` is true while walking, for
    /// five seconds afterwards, and for the first ten seconds of listening. `reading` is true while
    /// the app is making the fast RSSI requests to connected linked computers.
    @discardableResult
    mutating func update(
        linked: Set<CBUUID>, at now: TimeInterval, moving: Bool = false, reading: Bool = false
    ) -> Bool {
        let gap = now - lastUpdate
        if gap > Self.enterWindow { awakeSince = now }
        lastUpdate = now
        guard let listeningSince else {
            readingSince = nil
            return locked
        }
        if reading {
            if readingSince == nil || gap > Self.fastReadGap { readingSince = now }
        } else {
            readingSince = nil
        }
        readings = readings.mapValues { $0.filter { now - $0.time <= Self.silence } }.filter { !$0.value.isEmpty }
        let window =
            locked
            ? goneWindow(linked: linked, at: now, since: listeningSince, moving: moving)
            : nearWindow(linked: linked, at: now, moving: moving)
        if let window {
            locked.toggle()
            readings = readings.mapValues { $0.filter { now - $0.time <= window } }.filter { !$0.value.isEmpty }
        }
        return locked
    }

    /// The signal that decisions about this computer are based on, or nil when it is silent.
    func signal(of computer: CBUUID, at now: TimeInterval) -> Int? {
        median(computer, at: now, window: locked ? Self.leaveWindow : Self.enterWindow)
            ?? readings[computer]?.last?.dbm
    }

    /// A median over `window`, or nil with fewer than `minimum` readings there. Used by room measurement.
    func recentMedian(
        of computer: CBUUID, window: TimeInterval, minimum: Int = 1, at now: TimeInterval
    ) -> Int? {
        median(computer, at: now, window: window, minimum: minimum)
    }

    /// True when no linked computer has a reading left and the app has been awake and listening
    /// for at least eight seconds.
    func notHeard(linked: Set<CBUUID>, at now: TimeInterval) -> Bool {
        guard let listeningSince, !linked.isEmpty else { return false }
        guard now - max(listeningSince, awakeSince) >= Self.signalWait else { return false }
        return linked.allSatisfy { computer in
            readings[computer]?.contains { now - $0.time <= Self.silence } != true
        }
    }

    // MARK: Rules

    private func nearWindow(linked: Set<CBUUID>, at now: TimeInterval, moving: Bool) -> TimeInterval? {
        for computer in linked {
            if let window = standardNearWindow(computer, at: now) { return window }
        }
        guard moving else { return nil }
        var longer = false
        for computer in linked {
            if let window = fastLockWindow(computer, at: now) {
                if window == Self.fastLockShort { return window }
                longer = true
            }
        }
        return longer ? Self.fastLockLong : nil
    }

    private func goneWindow(
        linked: Set<CBUUID>, at now: TimeInterval, since: TimeInterval, moving: Bool
    ) -> TimeInterval? {
        if linked.isEmpty { return Self.leaveWindow }
        var windows: [TimeInterval] = []
        for computer in linked {
            var window = standardGoneWindow(computer, at: now, since: since)
            if window == nil, moving {
                window = fastGoneWindow(computer, at: now, since: since)
            }
            guard let window else { return nil }
            windows.append(window)
        }
        return windows.max()
    }

    private func standardNearWindow(_ computer: CBUUID, at now: TimeInterval) -> TimeInterval? {
        guard let edge else {
            return readings[computer] != nil ? Self.silence : nil
        }
        let level = median(computer, at: now, window: Self.enterWindow)
        return level.map { $0 >= edge } == true ? Self.enterWindow : nil
    }

    private func standardGoneWindow(
        _ computer: CBUUID, at now: TimeInterval, since: TimeInterval
    ) -> TimeInterval? {
        guard readings[computer] != nil else {
            return now - max(since, awakeSince) >= Self.silence ? Self.silence : nil
        }
        guard let edge, now - since >= Self.leaveWindow else { return nil }
        let level = median(computer, at: now, window: Self.leaveWindow)
        return level.map { $0 < edge - Self.margin } == true ? Self.leaveWindow : nil
    }

    private func fastLockWindow(_ computer: CBUUID, at now: TimeInterval) -> TimeInterval? {
        guard let edge else { return nil }
        if let short = median(computer, at: now, window: Self.fastLockShort, minimum: Self.fastReadings),
            short >= edge + Self.fastLockDb
        {
            return Self.fastLockShort
        }
        if let long = median(computer, at: now, window: Self.fastLockLong, minimum: Self.fastReadings),
            long >= edge
        {
            return Self.fastLockLong
        }
        return nil
    }

    private func fastGoneWindow(
        _ computer: CBUUID, at now: TimeInterval, since: TimeInterval
    ) -> TimeInterval? {
        if let edge {
            let leaving = edge - Self.margin
            if let short = median(
                computer, at: now, window: Self.fastLeaveShort, minimum: Self.fastReadings),
                short <= leaving - Self.margin
            {
                return Self.fastLeaveShort
            }
            if let long = median(
                computer, at: now, window: Self.fastLeaveLong, minimum: Self.fastReadings),
                long < leaving
            {
                return Self.fastLeaveLong
            }
        }
        if silentGone(computer, at: now, since: since) { return Self.fastSilence }
        return nil
    }

    private func silentGone(_ computer: CBUUID, at now: TimeInterval, since: TimeInterval) -> Bool {
        guard let readingSince, now - readingSince >= Self.fastSilence else { return false }
        if let last = readings[computer]?.last {
            return now - last.time >= Self.fastSilence
        }
        return now - max(since, awakeSince) >= Self.fastSilence
    }

    /// The median reading over `window`, or nil with fewer than `minimum` readings.
    private func median(
        _ computer: CBUUID, at now: TimeInterval, window: TimeInterval, minimum: Int = 1
    ) -> Int? {
        let recent = (readings[computer] ?? [])
            .filter { now - $0.time <= window }
            .map(\.dbm)
            .sorted()
        guard recent.count >= minimum else { return nil }
        return recent[recent.count / 2]
    }
}
