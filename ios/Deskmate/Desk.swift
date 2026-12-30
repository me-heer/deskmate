import Combine
import CoreBluetooth
import FamilyControls
import ManagedSettings
import SwiftUI

/// The app's one state. It listens to the computers, decides whether you are at your desk, and locks
/// your apps. Screens only show it and call its functions.
@MainActor @Observable
final class Desk {
    private(set) var settings: Settings { didSet { if settings != oldValue { save() } } }
    private(set) var radioState = Radio.State.starting
    /// The strongest signal of a linked computer in dBm, or nil while none is heard.
    private(set) var signal: Int?
    /// Computers that answered while `isSearching`.
    private(set) var nearby: [Computer] = []
    /// The last signal seen from a nearby computer, for ordering the list.
    private(set) var nearbySignals: [String: Int] = [:]
    private(set) var mayLock = false
    /// Why iOS last refused Screen Time access.
    private(set) var refusal: String?
    /// True once a linked computer has been heard since launch.
    private(set) var hasHeardSignal = false
    /// Shows the one-time "All set" words on Home after setup.
    var showAllSet = false
    /// Whether the 24-hour list testing phase is still running.
    private(set) var listPhaseOpen = false
    /// Linked computers whose Deskmate service went away since they were last heard.
    private(set) var stoppedComputers: Set<String> = []
    /// True when no linked computer has a reading and the app has been awake and listening for 8 s.
    private(set) var notHeard = false

    var isSearching = false {
        didSet {
            nearby = []
            nearbySignals = [:]
            radio.isSearching = isSearching
            if isSearching { radio.start() }
        }
    }

    @ObservationIgnored private var proximity: Proximity
    #if targetEnvironment(simulator)
        @ObservationIgnored private let radio: Radio = SimulatedRadio()
    #else
        @ObservationIgnored private let radio = Radio()
    #endif
    @ObservationIgnored private let walking = Walking()
    @ObservationIgnored private var protectedDataAvailable = true
    @ObservationIgnored private var listeningSince: TimeInterval?
    @ObservationIgnored private var fastTimer: Timer?
    @ObservationIgnored private var lastReadRequest = 0.0
    @ObservationIgnored private var measuring = 0
    @ObservationIgnored private var measureGeneration = 0
    @ObservationIgnored private var lifecycle: [NSObjectProtocol] = []
    @ObservationIgnored private var timer: Timer?
    @ObservationIgnored private var permission: AnyCancellable?
    @ObservationIgnored private var extraTime = UIBackgroundTaskIdentifier.invalid

    init() {
        let saved = UserDefaults.standard.data(forKey: "desk")
            .flatMap { try? JSONDecoder().decode(Settings.self, from: $0) }
        settings = saved ?? Settings()
        protectedDataAvailable = UIApplication.shared.isProtectedDataAvailable
        proximity = Proximity(locked: saved?.locked ?? false)
        listPhaseOpen = settings.listPhaseActive()
        if protectedDataAvailable { walking.start() }
        listen()
    }

    // MARK: Settings

    func link(_ computer: Computer) {
        let first = settings.computers.isEmpty
        settings.link(computer)
        radio.linked = linked
        refreshListPhase()
        if first { autoMeasureIfNeeded() }
    }

    func unlink(_ computer: Computer) {
        settings.unlink(computer)
        radio.linked = linked
    }

    func signal(for computer: Computer) -> Int? { nearbySignals[computer.id] }

    /// Starts or stops asking iOS to use Bluetooth. Also shows the permission prompt.
    func startRadio() { radio.start() }

    func choose(_ apps: FamilyActivitySelection) { settings.choose(apps) }

    /// Changes the reach by hand or with a desk measurement; that is not a room measurement.
    func setEdge(_ dbm: Int?) {
        var updated = settings
        updated.edge = dbm
        updated.roomReach = false
        settings = updated
    }

    private func setRoomEdge(_ dbm: Int) {
        var updated = settings
        updated.edge = dbm
        updated.roomReach = true
        settings = updated
    }

    /// Cancels measurements in progress. They return without changing the reach.
    func cancelMeasurements() { measureGeneration &+= 1 }

    /// Measures for 10 seconds where the phone is now. Returns whether it heard a computer.
    func measureDesk() async -> Bool {
        let generation = measureGeneration
        measuring += 1
        updateFastReads()
        defer {
            measuring -= 1
            updateFastReads()
        }
        var heard: [Int] = []
        for _ in 0..<10 {
            guard generation == measureGeneration,
                (try? await Task.sleep(for: .seconds(1))) != nil
            else { return false }
            guard !Task.isCancelled, generation == measureGeneration else { return false }
            if let signal { heard.append(signal) }
        }
        guard !Task.isCancelled, generation == measureGeneration, heard.count >= 5 else {
            return false
        }
        setEdge(Settings.edge(atDesk: heard.sorted()[heard.count / 2]))
        return true
    }

    /// Measures the whole room for 30 seconds: one 3-second median per second, each from at least
    /// three readings. Needs at least 15 of the 30 seconds.
    func measureRoom() async -> Bool {
        let generation = measureGeneration
        measuring += 1
        updateFastReads()
        defer {
            measuring -= 1
            updateFastReads()
        }
        var medians: [Int] = []
        for _ in 0..<30 {
            guard generation == measureGeneration,
                (try? await Task.sleep(for: .seconds(1))) != nil
            else { return false }
            guard !Task.isCancelled, generation == measureGeneration else { return false }
            let time = now
            if let median = linked.compactMap({
                proximity.recentMedian(of: $0, window: 3, minimum: 3, at: time)
            }).max() {
                medians.append(median)
            }
        }
        guard !Task.isCancelled, generation == measureGeneration,
            let edge = Settings.roomEdge(from: medians)
        else { return false }
        setRoomEdge(edge)
        return true
    }

    func finishSetup() {
        settings.isSetUp = true
        showAllSet = true
    }

    /// Right after the first laptop is linked, measure the desk without a screen of its own.
    private func autoMeasureIfNeeded() {
        let defaults = UserDefaults.standard
        guard !defaults.bool(forKey: "deskAutoMeasured") else { return }
        defaults.set(true, forKey: "deskAutoMeasured")
        let generation = measureGeneration
        Task { [weak self] in
            guard let self else { return }
            // Wait for the first heartbeat so the ten seconds are real measurements.
            var waited = 0.0
            while self.signal == nil && waited < 6 {
                try? await Task.sleep(for: .milliseconds(250))
                waited += 0.25
                guard self.measureGeneration == generation else { return }
            }
            guard self.measureGeneration == generation,
                UIApplication.shared.applicationState == .active
            else { return }
            _ = await self.measureDesk()
        }
    }

    /// Asks iOS for Screen Time access.
    func askToLock() async {
        do {
            try await AuthorizationCenter.shared.requestAuthorization(for: .individual)
            refusal = nil
        } catch FamilyControlsError.authorizationCanceled {
            refusal = nil
        } catch {
            refusal = "iOS did not allow it. \(error.localizedDescription)"
        }
    }

    // MARK: Listening and locking

    private var linked: Set<CBUUID> { Set(settings.computers.map(\.service)) }
    private var now: TimeInterval { TimeInterval(clock_gettime_nsec_np(CLOCK_MONOTONIC)) / 1e9 }

    private func listen() {
        radio.onState = { [unowned self] state in
            if (state == .on) != (radioState == .on) {
                let time = now
                let since: TimeInterval? = state == .on ? time : nil
                proximity.listen(since: since)
                listeningSince = since
            }
            radioState = state
            update()
        }
        radio.onSignal = { [unowned self] computer, dbm in
            nearbySignals[computer.uuidString] = dbm
            proximity.heard(computer, dbm: dbm, at: now)
            rest()
            update()
        }
        radio.onStopped = { [unowned self] in update() }
        radio.onLost = { [unowned self] in stayAwake() }
        radio.onFound = { [unowned self] computer in
            if let known = settings.computers.firstIndex(where: { $0.id == computer.id }) {
                settings.computers[known].name = computer.name
            } else if isSearching, !nearby.contains(computer) {
                nearby.append(computer)
            }
        }
        radio.linked = linked
        if settings.isSetUp || !linked.isEmpty { radio.start() }

        permission = AuthorizationCenter.shared.$authorizationStatus.receive(on: DispatchQueue.main)
            .sink { [unowned self] status in mayLock = status == .approved }
        timer = .scheduledTimer(withTimeInterval: 1, repeats: true) { [unowned self] _ in
            MainActor.assumeIsolated { update() }
        }
        let center = NotificationCenter.default
        for name in [
            UIApplication.didBecomeActiveNotification,
            UIApplication.willResignActiveNotification,
            UIApplication.protectedDataDidBecomeAvailableNotification,
            UIApplication.protectedDataWillBecomeUnavailableNotification,
        ] {
            lifecycle.append(
                center.addObserver(forName: name, object: nil, queue: .main) { [weak self] _ in
                    MainActor.assumeIsolated {
                        guard let self else { return }
                        if name == UIApplication.willResignActiveNotification {
                            self.cancelMeasurements()
                            self.updateFastReads()
                        } else if name == UIApplication.didBecomeActiveNotification
                            || name == UIApplication.protectedDataDidBecomeAvailableNotification
                        {
                            self.resumeMotion(at: self.now)
                            self.update()
                        } else {
                            self.update()
                        }
                    }
                })
        }
        shield()
    }

    private func update() {
        let time = now
        let stopped = Set(radio.stopped.map(\.uuidString))
        if stopped != stoppedComputers { stoppedComputers = stopped }
        let unlocked = refreshProtection(at: time)
        let moving = unlocked && isMoving(at: time)
        updateFastReads(at: time, moving: moving, unlocked: unlocked)
        proximity.edge = settings.edge
        if settings.isSetUp {
            let reading = fastTimer != nil && lastReadRequest > 0 && time - lastReadRequest <= 1.5
            let locked = proximity.update(linked: linked, at: time, moving: moving, reading: reading)
            if locked != settings.locked { settings.locked = locked }
        }
        let noSignal = proximity.notHeard(linked: linked, at: time)
        if noSignal != notHeard { notHeard = noSignal }
        let strongest = linked.compactMap { proximity.signal(of: $0, at: time) }.max()
        if strongest != nil { hasHeardSignal = true }
        if strongest != signal { signal = strongest }
        if !settings.locked { rest() }
        refreshListPhase()
    }

    private func isMoving(at time: TimeInterval) -> Bool {
        Movement.isMoving(at: time, walkingUntil: walking.walkingUntil, listeningSince: listeningSince)
    }

    /// Watches protected data because locked phones stop listening for motion. When it becomes
    /// available again, start motion and the ten-second start window over.
    private func refreshProtection(at time: TimeInterval) -> Bool {
        let unlocked = UIApplication.shared.isProtectedDataAvailable
        if unlocked != protectedDataAvailable {
            protectedDataAvailable = unlocked
            if unlocked {
                walking.start()
                if radioState == .on { listeningSince = time }
            } else {
                walking.stop()
            }
        }
        return unlocked
    }

    /// Starts motion and the ten-second start window when the app becomes active or unlocks, just
    /// as Android starts fresh when the screen turns on. A locked phone stops listening.
    private func resumeMotion(at time: TimeInterval) {
        let unlocked = UIApplication.shared.isProtectedDataAvailable
        protectedDataAvailable = unlocked
        if unlocked {
            walking.start()
            if radioState == .on { listeningSince = time }
        } else {
            walking.stop()
        }
    }

    private func refreshListPhase() {
        let open = settings.listPhaseActive()
        if open != listPhaseOpen { listPhaseOpen = open }
    }

    /// Calls readRSSI on connected linked computers about every 0.5 seconds while moving or
    /// measuring.
    private func updateFastReads() {
        let time = now
        let unlocked = refreshProtection(at: time)
        updateFastReads(at: time, moving: unlocked && isMoving(at: time), unlocked: unlocked)
    }

    private func updateFastReads(at time: TimeInterval, moving: Bool, unlocked: Bool) {
        let wanted = Movement.shouldFastPoll(
            moving: moving,
            measuring: measuring > 0,
            inBackground: UIApplication.shared.applicationState == .background,
            unlocked: unlocked
        )
        if wanted {
            guard fastTimer == nil else { return }
            let timer = Timer(timeInterval: 0.5, repeats: true) { [weak self] _ in
                MainActor.assumeIsolated {
                    guard let self else { return }
                    let time = self.now
                    let unlocked = self.refreshProtection(at: time)
                    self.updateFastReads(
                        at: time, moving: unlocked && self.isMoving(at: time), unlocked: unlocked)
                    if self.fastTimer != nil { self.pollReads(at: time) }
                }
            }
            RunLoop.main.add(timer, forMode: .common)
            fastTimer = timer
            pollReads(at: time)
        } else if fastTimer != nil {
            fastTimer?.invalidate()
            fastTimer = nil
            lastReadRequest = 0
        }
    }

    private func pollReads(at time: TimeInterval) {
        if radio.readSignals() {
            lastReadRequest = time
        } else {
            lastReadRequest = 0
        }
    }

    /// Losing the connection wakes the app only for a moment, but silence has to last 15 seconds
    /// before it counts as leaving. iOS gives about 30 on request.
    private func stayAwake() {
        guard settings.locked, extraTime == .invalid else { return }
        extraTime = UIApplication.shared.beginBackgroundTask { [unowned self] in rest() }
    }

    private func rest() {
        guard extraTime != .invalid else { return }
        UIApplication.shared.endBackgroundTask(extraTime)
        extraTime = .invalid
    }

    private func save() {
        UserDefaults.standard.set(try? JSONEncoder().encode(settings), forKey: "desk")
        refreshListPhase()
        shield()
    }

    /// iOS keeps a shield up until the app takes it down, even while the app is not running.
    private func shield() {
        let store = ManagedSettingsStore()
        guard settings.locked else { return store.clearAllSettings() }
        let apps = settings.apps
        store.shield.applications = Set(apps.applicationTokens.prefix(Settings.mostApps))
        store.shield.applicationCategories = .specific(apps.categoryTokens)
        store.shield.webDomains = Set(apps.webDomainTokens.prefix(Settings.mostApps))
        store.shield.webDomainCategories = .specific(apps.categoryTokens)
    }
}
