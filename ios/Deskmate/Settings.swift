import Foundation
import FamilyControls

/// What the phone remembers.
struct Settings: Codable, Equatable {
    var isSetUp = false
    var computers: [Computer] = []
    var apps = FamilyActivitySelection()
    var locked = false

    /// The weakest signal in dBm that locks the apps, or nil when any does.
    var edge: Int? = -65

    /// Wall-clock seconds when the first computer was linked in setup. The first day allows edits
    /// while locked; nil means an older install or a setup that has not linked a computer yet.
    var listPhaseStart: TimeInterval? = nil

    /// True when the reach came from measuring the whole room.
    var roomReach: Bool? = nil

    /// iOS shields at most this many single apps. Categories have no limit.
    static let mostApps = 50

    /// The first day after linking the first computer in setup.
    static let listPhaseDuration: TimeInterval = 24 * 60 * 60

    var appCount: Int { apps.applicationTokens.count + apps.categoryTokens.count + apps.webDomainTokens.count }

    /// Apps open below this signal, or nil when only silence opens them.
    var opensBelow: Int? { edge.map { $0 - Proximity.margin } }

    /// The edge for a desk where the signal is usually `dbm`. Very strong or weak spots are capped.
    static func edge(atDesk dbm: Int) -> Int { min(max(dbm, -75), -45) - 6 }

    /// The edge for the whole room, from one median per second. Needs at least 15 samples.
    static func roomEdge(from medians: [Int]) -> Int? {
        guard medians.count >= 15, let weakest = medians.min(), let strongest = medians.max() else {
            return nil
        }
        return min(max(min(weakest, strongest - Proximity.margin), -90), -51)
    }

    /// Whether the 24-hour editing phase is still running at `date`.
    func listPhaseActive(at date: Date = Date()) -> Bool {
        guard let start = listPhaseStart else { return false }
        let elapsed = date.timeIntervalSince1970 - start
        return elapsed >= 0 && elapsed < Self.listPhaseDuration
    }

    /// While locked, the list is read-only except during the first-day testing phase.
    func canEditList(at date: Date = Date()) -> Bool {
        !locked || listPhaseActive(at: date)
    }

    mutating func choose(_ new: FamilyActivitySelection, at date: Date = Date()) {
        guard canEditList(at: date) else { return }
        apps = new
    }

    mutating func link(_ computer: Computer, at date: Date = Date()) {
        if computers.isEmpty, !isSetUp, listPhaseStart == nil {
            listPhaseStart = date.timeIntervalSince1970
        }
        if !computers.contains(where: { $0.id == computer.id }) { computers.append(computer) }
    }

    mutating func unlink(_ computer: Computer) {
        if !locked { computers.removeAll { $0.id == computer.id } }
    }
}
