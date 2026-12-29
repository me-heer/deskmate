import DeskmateKit
import FamilyControls
import XCTest

@testable import Deskmate

final class SettingsTests: XCTestCase {
    private let mac = Computer(id: "DE5C3A7E-6B1D-4F0A-9C27-5C9BA6001122", name: "MacBook Pro")
    private let other = Computer(id: "DE5C3A7E-6B1D-4F0A-9C27-5C9BA6001123", name: "MacBook Air")

    /// Apps as iOS hands them out: sealed tokens. These open nothing, but compare like real ones.
    private func apps(_ numbers: UInt8...) throws -> FamilyActivitySelection {
        var selection = FamilyActivitySelection()
        for number in numbers {
            let token = ["data": Data(repeating: number, count: 128)]
            let json = try JSONEncoder().encode(token)
            selection.applicationTokens.insert(try JSONDecoder().decode(type(of: selection.applicationTokens).Element.self, from: json))
        }
        return selection
    }

    func testALockedListIsReadOnly() throws {
        var settings = Settings()
        settings.isSetUp = true
        settings.choose(try apps(1, 2))
        settings.link(mac)

        settings.locked = true
        settings.choose(try apps(2, 3))
        XCTAssertEqual(settings.apps.applicationTokens, try apps(1, 2).applicationTokens)
        settings.choose(try apps())
        XCTAssertEqual(settings.apps.applicationTokens, try apps(1, 2).applicationTokens)
        settings.unlink(mac)
        XCTAssertEqual(settings.computers, [mac])

        settings.locked = false
        settings.choose(try apps(3))
        XCTAssertEqual(settings.apps.applicationTokens, try apps(3).applicationTokens)
        settings.unlink(mac)
        XCTAssertEqual(settings.computers, [])
    }

    func testFirstDayPhaseAllowsEditsAnywhereAndNeverRestarts() throws {
        let start = Date(timeIntervalSince1970: 1_700_000_000)
        var settings = Settings()
        XCTAssertNil(settings.listPhaseStart)

        settings.link(mac, at: start)
        XCTAssertEqual(settings.listPhaseStart, start.timeIntervalSince1970)
        XCTAssertTrue(settings.listPhaseActive(at: start))
        XCTAssertTrue(settings.listPhaseActive(at: start.addingTimeInterval(Settings.listPhaseDuration - 1)))
        XCTAssertFalse(settings.listPhaseActive(at: start.addingTimeInterval(Settings.listPhaseDuration)))
        XCTAssertFalse(settings.listPhaseActive(at: start.addingTimeInterval(-1)))

        settings.locked = true
        settings.choose(try apps(1, 2), at: start.addingTimeInterval(60))
        XCTAssertEqual(settings.apps.applicationTokens, try apps(1, 2).applicationTokens)
        settings.choose(try apps(2), at: start.addingTimeInterval(120))
        XCTAssertEqual(settings.apps.applicationTokens, try apps(2).applicationTokens)

        settings.choose(try apps(3), at: start.addingTimeInterval(Settings.listPhaseDuration))
        XCTAssertEqual(settings.apps.applicationTokens, try apps(2).applicationTokens)
        settings.choose(try apps(4), at: start.addingTimeInterval(-60))
        XCTAssertEqual(settings.apps.applicationTokens, try apps(2).applicationTokens)

        settings.locked = false
        settings.choose(try apps(5), at: start.addingTimeInterval(Settings.listPhaseDuration + 100))
        XCTAssertEqual(settings.apps.applicationTokens, try apps(5).applicationTokens)

        settings.unlink(mac)
        settings.link(mac, at: start.addingTimeInterval(200_000))
        XCTAssertEqual(settings.listPhaseStart, start.timeIntervalSince1970)
        settings.link(other, at: start.addingTimeInterval(300_000))
        XCTAssertEqual(settings.listPhaseStart, start.timeIntervalSince1970)
    }

    func testSetupThatWasAlreadyDoneGetsNoPhase() {
        let start = Date(timeIntervalSince1970: 1_700_000_000)
        var settings = Settings()
        settings.isSetUp = true
        settings.link(mac, at: start)
        XCTAssertNil(settings.listPhaseStart)
        XCTAssertFalse(settings.listPhaseActive(at: start))
    }

    func testADeskLocksSixBelowItsSignalAndCapsExtremes() {
        XCTAssertEqual(Settings.edge(atDesk: -54), -60)
        XCTAssertEqual(Settings.edge(atDesk: -30), -51)
        XCTAssertEqual(Settings.edge(atDesk: -90), -81)
    }

    func testRoomEdgeUsesUnevenReadingsAndLimits() {
        let uneven = [-55, -60, -58, -70, -80, -65, -62, -59, -63, -61, -67, -64, -66, -68, -57]
        XCTAssertEqual(Settings.roomEdge(from: uneven), -80)
        let near = [-52, -55, -57, -59, -60, -58, -56, -54, -57, -55, -59, -58, -56, -57, -50]
        XCTAssertEqual(Settings.roomEdge(from: near), -60)
        XCTAssertEqual(Settings.roomEdge(from: Array(repeating: -99, count: 15) + [-50]), -90)
        XCTAssertEqual(Settings.roomEdge(from: Array(repeating: -50, count: 15) + [-45]), -51)
        XCTAssertNil(Settings.roomEdge(from: Array(repeating: -60, count: 14)))
        XCTAssertEqual(Settings.roomEdge(from: Array(repeating: -60, count: 15)), -66)
    }

    func testDecodesJSONSavedBy310() throws {
        let json = """
            {"isSetUp":true,"apps":{"includeEntireCategory":false,"untokenizedApplicationIdentifiers":[],"untokenizedWebDomainIdentifiers":[],"webDomainTokens":[],"untokenizedCategoryIdentifiers":[],"categoryTokens":[],"applicationTokens":[]},"computers":[{"name":"MacBook Pro","id":"DE5C3A7E-6B1D-4F0A-9C27-5C9BA6001122"}],"locked":true,"edge":-65}
            """
        let settings = try JSONDecoder().decode(Settings.self, from: Data(json.utf8))
        XCTAssertTrue(settings.isSetUp)
        XCTAssertTrue(settings.locked)
        XCTAssertEqual(settings.edge, -65)
        XCTAssertEqual(settings.computers, [mac])
        XCTAssertNil(settings.listPhaseStart)
        XCTAssertNil(settings.roomReach)
        XCTAssertFalse(settings.listPhaseActive(at: Date(timeIntervalSince1970: 1_700_000_000)))

        var copy = settings
        copy.choose(try apps(1), at: Date(timeIntervalSince1970: 1_700_000_000))
        XCTAssertEqual(copy.appCount, 0, "an old install outside setup gets no testing phase")
    }

    func testEverythingIsRemembered() throws {
        var settings = Settings()
        settings.isSetUp = true
        settings.locked = true
        settings.link(mac)
        settings.choose(try apps(1))
        settings.edge = nil
        settings.roomReach = true
        let copy = try JSONDecoder().decode(Settings.self, from: JSONEncoder().encode(settings))
        XCTAssertNil(copy.edge)
        XCTAssertEqual(copy.roomReach, true)
        XCTAssertEqual(copy, settings)
    }

    func testReadsTheUUIDsOfTheProtocol() throws {
        let service = try XCTUnwrap(Beacon.service(address: "5c-9b-a6-00-11-22"))
        XCTAssertEqual(service.uuidString, mac.id)
        XCTAssertTrue(Beacon.isService(service))
        XCTAssertFalse(Beacon.isService(Beacon.heartbeat))
        XCTAssertNil(Beacon.service(address: ""))
    }
}
