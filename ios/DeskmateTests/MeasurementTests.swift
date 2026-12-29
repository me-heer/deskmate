import XCTest

@testable import Deskmate

final class MeasurementTests: XCTestCase {
    private static var desks: [Desk] = []
    private var saved: [String: Any] = [:]
    private var absent: Set<String> = []

    override func setUp() {
        saved = [:]
        absent = []
        for key in ["desk", "signal", "deskAutoMeasured"] {
            if let value = UserDefaults.standard.object(forKey: key) {
                saved[key] = value
            } else {
                absent.insert(key)
            }
        }
    }

    override func tearDown() {
        for (key, value) in saved {
            UserDefaults.standard.set(value, forKey: key)
        }
        for key in absent {
            UserDefaults.standard.removeObject(forKey: key)
        }
    }

    @MainActor
    func testBackgroundCancelsDeskAndRoomMeasurementsWithoutSaving() async throws {
        var seed = Settings()
        seed.isSetUp = true
        seed.computers = [
            Computer(id: "DE5C3A7E-6B1D-4F0A-9C27-5C9BA6001122", name: "MacBook Pro")
        ]
        seed.edge = -70
        seed.roomReach = true
        UserDefaults.standard.set(try JSONEncoder().encode(seed), forKey: "desk")
        UserDefaults.standard.set("52", forKey: "signal")

        let desk = Desk()
        Self.desks.append(desk)

        let deskTask = Task { await desk.measureDesk() }
        try await Task.sleep(for: .milliseconds(1_200))
        NotificationCenter.default.post(
            name: UIApplication.willResignActiveNotification, object: nil)
        let deskResult = await deskTask.value
        XCTAssertFalse(deskResult, "leaving cancels a desk measurement")
        XCTAssertEqual(desk.settings.edge, -70)
        XCTAssertEqual(desk.settings.roomReach, true)

        let roomTask = Task { await desk.measureRoom() }
        try await Task.sleep(for: .milliseconds(1_200))
        NotificationCenter.default.post(
            name: UIApplication.willResignActiveNotification, object: nil)
        let roomResult = await roomTask.value
        XCTAssertFalse(roomResult, "leaving cancels a room measurement")
        XCTAssertEqual(desk.settings.edge, -70)
        XCTAssertEqual(desk.settings.roomReach, true)
    }
}
