import Foundation

enum HomeSignalStatus: Equatable {
    case none
    case stopped(String)
    case notHeard
}

/// What Home says when no linked computer has been heard.
enum HomeSignal {
    static let noSignal = "No signal"

    static func status(
        bluetoothOn: Bool,
        locked: Bool,
        computers: [Computer],
        stoppedComputerIDs: Set<String>,
        notHeard: Bool
    ) -> HomeSignalStatus {
        guard bluetoothOn, !locked, !computers.isEmpty, notHeard else { return .none }
        if let stopped = computers.first(where: { stoppedComputerIDs.contains($0.id) }) {
            return .stopped(stopped.name)
        }
        return .notHeard
    }

    static func message(for status: HomeSignalStatus) -> String? {
        switch status {
        case .none:
            return nil
        case .stopped(let name):
            return
                "Deskmate isn’t answering on \(name), so nothing locks. Wake the laptop or open Deskmate on it."
        case .notHeard:
            return
                "Your apps are open. Your phone can’t hear your laptop. At your desk? Open Deskmate on it."
        }
    }
}
