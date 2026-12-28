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
    @ObservationIgnored private var timer: Timer?
    @ObservationIgnored private var permission: AnyCancellable?
    @ObservationIgnored private var extraTime = UIBackgroundTaskIdentifier.invalid

    init() {
        let saved = UserDefaults.standard.data(forKey: "desk")
            .flatMap { try? JSONDecoder().decode(Settings.self, from: $0) }
        settings = saved ?? Settings()
        proximity = Proximity(locked: saved?.locked ?? false)
        listen()
    }

    // MARK: Settings

    func link(_ computer: Computer) {
        let first = settings.computers.isEmpty
        settings.link(computer)
        radio.linked = linked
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

    func setEdge(_ dbm: Int?) { settings.edge = dbm }

    /// Measures for 10 seconds where the phone is now. Returns whether it heard a computer.
    func measureDesk() async -> Bool {
        var heard: [Int] = []
        for _ in 0..<10 {
            guard (try? await Task.sleep(for: .seconds(1))) != nil else { return false }
            if let signal { heard.append(signal) }
        }
        guard heard.count >= 5 else { return false }
        settings.edge = Settings.edge(atDesk: heard.sorted()[heard.count / 2])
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
        Task { [weak self] in
            guard let self else { return }
            // Wait for the first heartbeat so the ten seconds are real measurements.
            var waited = 0.0
            while self.signal == nil && waited < 6 {
                try? await Task.sleep(for: .milliseconds(250))
                waited += 0.25
            }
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
            if (state == .on) != (radioState == .on) { proximity.listen(since: state == .on ? now : nil) }
            radioState = state
            update()
        }
        radio.onSignal = { [unowned self] computer, dbm in
            nearbySignals[computer.uuidString] = dbm
            proximity.heard(computer, dbm: dbm, at: now)
            rest()
            update()
        }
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
        shield()
    }

    private func update() {
        proximity.edge = settings.edge
        if settings.isSetUp {
            let locked = proximity.update(linked: linked, at: now)
            if locked != settings.locked { settings.locked = locked }
        }
        let strongest = linked.compactMap { proximity.signal(of: $0, at: now) }.max()
        if strongest != nil { hasHeardSignal = true }
        if strongest != signal { signal = strongest }
        if !settings.locked { rest() }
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
