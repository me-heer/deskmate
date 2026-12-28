import DeskmateKit
import FamilyControls
import XCTest

@testable import Deskmate

final class SettingsTests: XCTestCase {
    private let mac = Computer(id: "DE5C3A7E-6B1D-4F0A-9C27-5C9BA6001122", name: "MacBook Pro")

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

    func testALockedListOnlyGrows() throws {
        var settings = Settings()
        settings.choose(try apps(1, 2))
        settings.link(mac)

        settings.locked = true
        settings.choose(try apps(2, 3))
        XCTAssertEqual(settings.apps.applicationTokens, try apps(1, 2, 3).applicationTokens)
        settings.unlink(mac)
        XCTAssertEqual(settings.computers, [mac])

        settings.locked = false
        settings.choose(try apps(3))
        XCTAssertEqual(settings.apps.applicationTokens, try apps(3).applicationTokens)
        settings.unlink(mac)
        XCTAssertEqual(settings.computers, [])
    }

    func testADeskLocksSixBelowItsSignalAndCapsExtremes() {
        XCTAssertEqual(Settings.edge(atDesk: -54), -60)
        XCTAssertEqual(Settings.edge(atDesk: -30), -51)
        XCTAssertEqual(Settings.edge(atDesk: -90), -81)
    }

    func testEverythingIsRemembered() throws {
        var settings = Settings()
        settings.isSetUp = true
        settings.locked = true
        settings.link(mac)
        settings.choose(try apps(1))
        settings.edge = nil
        let copy = try JSONDecoder().decode(Settings.self, from: JSONEncoder().encode(settings))
        XCTAssertNil(copy.edge)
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
