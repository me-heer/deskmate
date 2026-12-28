import CoreBluetooth
import XCTest

@testable import Deskmate

/// The cases of `ProximityTest.kt` that apply here, and what only happens on iOS.
final class ProximityTests: XCTestCase {
    private let air = CBUUID(string: "DE5C3A7E-6B1D-4F0A-9C27-5C9BA6001122")
    private let other = CBUUID(string: "DE5C3A7E-6B1D-4F0A-9C27-5C9BA6003344")
    private var now = 1_000.0

    /// The signal is usually -60 at the desk, so apps lock at -66 and open below -72.
    private func phone(edge: Int? = -66, locked: Bool = false) -> Proximity {
        var phone = Proximity(locked: locked)
        phone.edge = edge
        phone.listen(since: now)
        phone.update(linked: [air], at: now)
        return phone
    }

    /// Runs `seconds` of one update a second, hearing a computer at `dbm` each time unless it is nil.
    @discardableResult
    private func run(_ phone: inout Proximity, _ seconds: Int, _ dbm: Int?, from computer: CBUUID? = nil) -> Bool {
        for _ in 0..<seconds {
            now += 1
            if let dbm { phone.heard(computer ?? air, dbm: dbm, at: now) }
            phone.update(linked: [air], at: now)
        }
        return phone.locked
    }

    func testLocksNearAndUnlocksOnceGone() {
        var phone = phone()
        XCTAssertTrue(run(&phone, 5, -50))
        XCTAssertTrue(run(&phone, 12, nil), "a short dropout is not leaving")
        XCTAssertFalse(run(&phone, 5, nil))
    }

    func testIgnoresAWeakOrUnlinkedComputer() {
        var atDesk = phone()
        XCTAssertFalse(run(&atDesk, 60, -72))
        var inRoom = phone(edge: -78)
        XCTAssertTrue(run(&inRoom, 60, -72), "the same signal is inside the wider reach")
        var unlinked = phone()
        XCTAssertFalse(run(&unlinked, 60, -40, from: other))
    }

    func testHoldsBetweenTheTwoEdges() {
        var free = phone()
        XCTAssertFalse(run(&free, 60, -69))
        var locked = phone(locked: true)
        XCTAssertTrue(run(&locked, 60, -69))
        XCTAssertTrue(run(&locked, 60, -72))
        XCTAssertFalse(run(&locked, 60, -73))
    }

    func testStrayReadingsDoNotDecide() {
        var atDesk = phone(locked: true)
        for _ in 0..<10 {
            XCTAssertTrue(run(&atDesk, 1, -95))
            XCTAssertTrue(run(&atDesk, 4, -55))
        }
        var left = phone(locked: true)
        for _ in 0..<3 {
            run(&left, 1, -62)
            run(&left, 4, -80)
        }
        XCTAssertFalse(left.locked, "a spike now and then must not keep it locked")
    }

    func testShrinkingTheReachOpensAppsThatAreOutsideIt() {
        var phone = phone(edge: -78)
        XCTAssertTrue(run(&phone, 20, -75))
        phone.edge = -66
        XCTAssertFalse(run(&phone, 2, -75))
    }

    func testAnywhereLocksAtAnyStrengthUntilSilence() {
        var phone = phone(edge: nil)
        XCTAssertTrue(run(&phone, 1, -99))
        XCTAssertTrue(run(&phone, 60, -99))
        XCTAssertTrue(run(&phone, 15, nil))
        XCTAssertFalse(run(&phone, 1, nil))
    }

    func testAnyOneOfSeveralComputersKeepsItLocked() {
        var phone = phone(locked: true)
        for second in 1...60 {
            now += 1
            phone.heard(air, dbm: -90, at: now)
            if second <= 30 { phone.heard(other, dbm: -50, at: now) }
            phone.update(linked: [air, other], at: now)
            if second <= 30 { XCTAssertTrue(phone.locked) }
        }
        XCTAssertFalse(phone.locked)
    }

    func testBluetoothOffIsNotLeaving() {
        var phone = phone(locked: true)
        phone.listen(since: nil)
        XCTAssertTrue(run(&phone, 120, nil))
        phone.listen(since: now)
        XCTAssertTrue(run(&phone, 14, nil), "silence only counts while Bluetooth is on")
        XCTAssertFalse(run(&phone, 1, nil))
    }

    func testTimeSpentSuspendedIsNotSilence() {
        var phone = phone()
        run(&phone, 10, -50)
        now += 600
        phone.update(linked: [air], at: now)
        XCTAssertTrue(phone.locked, "the app was not running, so it could not hear the computer")
        XCTAssertTrue(run(&phone, 14, nil))
        XCTAssertFalse(run(&phone, 1, nil))
    }

    func testHeartbeatsEveryTwoSecondsAreEnough() {
        var phone = phone()
        for _ in 0..<3 {
            run(&phone, 1, -55)
            run(&phone, 1, nil)
        }
        XCTAssertTrue(phone.locked)
        var seconds = 0
        while phone.locked, seconds < 60 {
            run(&phone, 1, seconds % 2 == 0 ? -85 : nil)
            seconds += 1
        }
        XCTAssertTrue((4...9).contains(seconds), "opened after \(seconds) s")
    }
}
