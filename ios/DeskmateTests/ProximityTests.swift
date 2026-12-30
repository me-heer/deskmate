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

    // MARK: Moving and fast rules

    /// One update after [step] seconds, with one reading at [dbm] unless it is nil.
    @discardableResult
    private func hold(
        _ phone: inout Proximity,
        _ step: TimeInterval,
        _ dbm: Int?,
        moving: Bool = false,
        reading: Bool = false,
        linked: Set<CBUUID>? = nil
    ) -> Bool {
        now += step
        if let dbm { phone.heard(air, dbm: dbm, at: now) }
        return phone.update(linked: linked ?? [air], at: now, moving: moving, reading: reading)
    }

    private func measuring(edge: Int? = -66, locked: Bool = false) -> Proximity {
        var phone = Proximity(locked: locked)
        phone.edge = edge
        phone.listen(since: now)
        return phone
    }

    private func lockTime(moving: Bool) -> Double {
        now = 1_000
        var phone = measuring()
        for _ in 0..<60 { hold(&phone, 0.25, -88, moving: moving, reading: moving) }
        let start = now
        for _ in 0..<80 {
            if hold(&phone, 0.25, -54, moving: moving, reading: moving) { return now - start }
        }
        return -1
    }

    private func unlockTime(moving: Bool) -> Double {
        now = 1_000
        var phone = measuring(locked: true)
        for _ in 0..<60 { hold(&phone, 0.25, -54, moving: moving, reading: moving) }
        let start = now
        for _ in 0..<80 {
            if !hold(&phone, 0.25, -88, moving: moving, reading: moving) { return now - start }
        }
        return -1
    }

    func testFlickerCaseLocksOnceAndStaysLocked() {
        now = 1_000
        var phone = measuring()
        for _ in 0..<30 { hold(&phone, 1.0, -88) }
        let start = now
        var changes: [(Double, Bool)] = []
        var last = phone.locked
        for _ in 0..<10 {
            let locked = hold(&phone, 1.0, -54)
            if locked != last {
                last = locked
                changes.append((now - start, locked))
            }
        }
        XCTAssertEqual(changes.map(\.0), [3.0])
        XCTAssertEqual(changes.map(\.1), [true])
        XCTAssertTrue(phone.locked)
    }

    func testMovingJumpsAreFastAndStillJumpsKeepTodaysTiming() {
        let movingLock = lockTime(moving: true)
        let movingUnlock = unlockTime(moving: true)
        let stillLock = lockTime(moving: false)
        let stillUnlock = unlockTime(moving: false)
        XCTAssertTrue((0.5...1.5).contains(movingLock), "moving lock took \(movingLock) s")
        XCTAssertTrue((1.5...3.5).contains(movingUnlock), "moving unlock took \(movingUnlock) s")
        XCTAssertEqual(stillLock, 2.75, accuracy: 0.001)
        XCTAssertEqual(stillUnlock, 4.75, accuracy: 0.001)
        XCTAssertLessThan(movingLock, stillLock)
        XCTAssertLessThan(movingUnlock, stillUnlock)
    }

    func testFastLockShortRuleBoundaryAndFourReadings() {
        func locks(_ strong: Int, readings: Int = 4, weak: Int = 8) -> Bool {
            now = 1_000
            var phone = measuring()
            for index in 0..<weak {
                phone.heard(air, dbm: -85, at: now + Double(index + 1) * 0.25)
            }
            for index in 0..<readings {
                phone.heard(air, dbm: strong, at: now + 2.0 + Double(index + 1) * 0.25)
            }
            let when = now + 2.0 + Double(readings) * 0.25
            return phone.update(linked: [air], at: when, moving: true, reading: true)
        }
        XCTAssertTrue(locks(-62), "edge + 4 locks on the 1.2 s median")
        XCTAssertFalse(locks(-63), "edge + 3 does not pass the 1.2 s limit")
        XCTAssertFalse(locks(-50, readings: 3, weak: 4), "three recent readings are not enough")
    }

    func testFastLockLongRuleBoundary() {
        func locks(_ strong: Int) -> Bool {
            now = 1_000
            var phone = measuring()
            _ = phone.update(linked: [air], at: now)
            for index in 0..<6 { phone.heard(air, dbm: -85, at: now + Double(index + 1) * 0.25) }
            for index in 0..<5 {
                phone.heard(air, dbm: strong, at: now + 3.0 + Double(index + 1) * 0.25)
            }
            let when = now + 4.25
            return phone.update(linked: [air], at: when, moving: true, reading: true)
        }
        XCTAssertTrue(locks(-66), "edge passes the 3 s median")
        XCTAssertFalse(locks(-67), "edge - 1 does not pass the 3 s median")
    }

    func testFastOpenShortRuleBoundary() {
        func opens(_ weak: Int) -> Bool {
            now = 1_000
            var phone = measuring(locked: true)
            _ = phone.update(linked: [air], at: now)
            for index in 0..<12 { phone.heard(air, dbm: -50, at: now + Double(index + 1) * 0.25) }
            for index in 0..<10 {
                phone.heard(air, dbm: weak, at: now + 3.25 + Double(index) * 0.25)
            }
            let when = now + 5.5
            return !phone.update(linked: [air], at: when, moving: true, reading: true)
        }
        XCTAssertTrue(opens(-78), "edge - 12 opens on the 2.5 s median")
        XCTAssertFalse(opens(-77), "edge - 11 does not pass the 2.5 s limit")
    }

    func testFastOpenLongRuleBoundary() {
        func opens(_ weak: Int) -> Bool {
            now = 1_000
            var phone = measuring(locked: true)
            _ = phone.update(linked: [air], at: now)
            for index in 0..<11 {
                phone.heard(air, dbm: weak, at: now + 1.25 + Double(index) * 0.5)
            }
            let when = now + 7.0
            return !phone.update(linked: [air], at: when, moving: true, reading: true)
        }
        XCTAssertTrue(opens(-73), "below edge - 6 opens on the 6 s median")
        XCTAssertFalse(opens(-72), "edge - 6 is not below the limit")
    }

    func testFastOpenNeedsFourReadings() {
        now = 1_000
        var phone = measuring(locked: true)
        _ = phone.update(linked: [air], at: now)
        for _ in 0..<3 { hold(&phone, 0.25, -90, moving: true, reading: true) }
        XCTAssertTrue(phone.locked, "three readings are not enough")
        let locked = hold(&phone, 0.25, -90, moving: true, reading: true)
        XCTAssertFalse(locked, "a fourth reading makes the 2.5 s median decide")
    }

    func testFastSilenceNeedsContinuousReadingAndMoving() {
        func unlocks(reading: Bool, moving: Bool) -> Bool {
            now = 1_000
            var phone = measuring(locked: true)
            _ = phone.update(linked: [air], at: now, moving: moving, reading: reading)
            for _ in 0..<8 { _ = hold(&phone, 0.5, -50, moving: moving, reading: reading) }
            for _ in 0..<3 {
                XCTAssertTrue(hold(&phone, 1.0, nil, moving: moving, reading: reading))
            }
            return !hold(&phone, 1.0, nil, moving: moving, reading: reading)
        }
        XCTAssertTrue(unlocks(reading: true, moving: true), "4 s of silence while reading opens")
        XCTAssertFalse(unlocks(reading: false, moving: true), "silence without reading requests proves nothing")
        XCTAssertFalse(unlocks(reading: true, moving: false), "still uses the 15 s silence window")
    }

    func testPauseDuringFastSilenceProvesNothing() {
        now = 1_000
        var phone = measuring(locked: true)
        _ = phone.update(linked: [air], at: now, moving: true, reading: true)
        for _ in 0..<8 { _ = hold(&phone, 0.5, -50, moving: true, reading: true) }
        for _ in 0..<2 { XCTAssertTrue(hold(&phone, 1.0, nil, moving: true, reading: true)) }
        now += 600
        XCTAssertTrue(hold(&phone, 0, nil, moving: true, reading: true), "the paused time is not silence")
        for _ in 0..<3 {
            XCTAssertTrue(hold(&phone, 1.0, nil, moving: true, reading: true))
        }
        XCTAssertFalse(hold(&phone, 1.0, nil, moving: true, reading: true), "four awake seconds open")
    }

    func testFirstTenSecondsOfListeningCountAsMoving() {
        XCTAssertTrue(Movement.isMoving(at: 1_009.9, walkingUntil: 0, listeningSince: 1_000))
        XCTAssertFalse(Movement.isMoving(at: 1_010.0, walkingUntil: 0, listeningSince: 1_000))
        XCTAssertTrue(Movement.isMoving(at: 1_004.0, walkingUntil: 1_005.0, listeningSince: 900))
        XCTAssertFalse(Movement.isMoving(at: 1_005.0, walkingUntil: 1_005.0, listeningSince: 900))
    }

    func testNotHeardWaitsEightAwakeListeningSeconds() {
        now = 1_000
        var phone = Proximity(locked: false)
        phone.edge = -66
        phone.listen(since: now)
        phone.update(linked: [air], at: now)
        for _ in 0..<7 { _ = hold(&phone, 1.0, nil, linked: [air]) }
        XCTAssertFalse(phone.notHeard(linked: [air], at: now))
        _ = hold(&phone, 0.9, nil, linked: [air])
        XCTAssertFalse(phone.notHeard(linked: [air], at: now))
        _ = hold(&phone, 0.1, nil, linked: [air])
        XCTAssertTrue(phone.notHeard(linked: [air], at: now))
    }

    func testNotHeardWaitsFromAwakeAfterSuspension() {
        now = 1_000
        var phone = Proximity(locked: false)
        phone.edge = -66
        phone.listen(since: now)
        phone.update(linked: [air], at: now)
        now += 600
        phone.update(linked: [air], at: now)
        XCTAssertFalse(phone.notHeard(linked: [air], at: now))
        for _ in 0..<7 { _ = hold(&phone, 1.0, nil, linked: [air]) }
        XCTAssertFalse(phone.notHeard(linked: [air], at: now))
        _ = hold(&phone, 1.0, nil, linked: [air])
        XCTAssertTrue(phone.notHeard(linked: [air], at: now))
    }

    func testNotHeardNeedsNoReadingForAnyLinkedComputer() {
        now = 1_000
        var phone = Proximity(locked: false)
        phone.edge = -66
        phone.listen(since: now)
        phone.update(linked: [air, other], at: now)
        for _ in 0..<8 { _ = hold(&phone, 1.0, nil, linked: [air, other]) }
        XCTAssertTrue(phone.notHeard(linked: [air, other], at: now))
        XCTAssertFalse(phone.notHeard(linked: [], at: now))

        phone.heard(air, dbm: -90, at: now)
        phone.update(linked: [air, other], at: now)
        XCTAssertFalse(phone.notHeard(linked: [air, other], at: now))
        XCTAssertTrue(phone.notHeard(linked: [other], at: now), "an unlinked computer does not count")

        for _ in 0..<16 { _ = hold(&phone, 1.0, nil, linked: [air, other]) }
        XCTAssertTrue(phone.notHeard(linked: [air, other], at: now), "old readings expire")
    }

    func testWaitingForSignalDoesNotChangeLockDecisions() {
        now = 1_000
        var lockedPhone = phone(locked: true)
        XCTAssertTrue(run(&lockedPhone, 8, nil))
        XCTAssertTrue(lockedPhone.notHeard(linked: [air], at: now))
        XCTAssertFalse(run(&lockedPhone, 7, nil), "silence still opens after 15 s, not 8")

        var freePhone = phone(locked: false)
        XCTAssertFalse(run(&freePhone, 8, nil))
        XCTAssertTrue(freePhone.notHeard(linked: [air], at: now))
    }
}
