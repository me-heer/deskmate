import FamilyControls

/// What the phone remembers.
struct Settings: Codable, Equatable {
    var isSetUp = false
    var computers: [Computer] = []
    var apps = FamilyActivitySelection()
    var locked = false

    /// The weakest signal in dBm that locks the apps, or nil when any does.
    var edge: Int? = -65

    /// iOS shields at most this many single apps. Categories have no limit.
    static let mostApps = 50

    var appCount: Int { apps.applicationTokens.count + apps.categoryTokens.count + apps.webDomainTokens.count }

    /// Apps open below this signal, or nil when only silence opens them.
    var opensBelow: Int? { edge.map { $0 - Proximity.margin } }

    /// The edge for a desk where the signal is usually `dbm`. Very strong or weak spots are capped.
    static func edge(atDesk dbm: Int) -> Int { min(max(dbm, -75), -45) - 6 }

    // While locked, the apps and computers can only get stricter. The edge stays adjustable, because
    // the desk is the only place to get it right.

    mutating func choose(_ new: FamilyActivitySelection) {
        guard locked else { return apps = new }
        apps.applicationTokens.formUnion(new.applicationTokens)
        apps.categoryTokens.formUnion(new.categoryTokens)
        apps.webDomainTokens.formUnion(new.webDomainTokens)
    }

    mutating func link(_ computer: Computer) {
        if !computers.contains(where: { $0.id == computer.id }) { computers.append(computer) }
    }

    mutating func unlink(_ computer: Computer) {
        if !locked { computers.removeAll { $0.id == computer.id } }
    }
}
