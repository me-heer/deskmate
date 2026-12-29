import XCTest

@testable import Deskmate

final class WalkingTests: XCTestCase {
    func testWalkInGIsDetectedAndHeldForFiveSeconds() {
        var clock = 1_000.0
        let walking = Walking(now: { clock })
        var last = clock
        for index in 0..<60 {
            let time = 1_000 + Double(index) * 0.05
            clock = time
            last = time
            let g = 1.0 + 0.25 * sin(2 * Double.pi * 2 * (time - 1_000))
            walking.add(g, at: time)
        }
        XCTAssertEqual(walking.walkingUntil, last + 5, accuracy: 0.001)
        XCTAssertTrue(
            Movement.isMoving(at: last + 4.99, walkingUntil: walking.walkingUntil, listeningSince: nil))
        XCTAssertFalse(
            Movement.isMoving(at: last + 5.0, walkingUntil: walking.walkingUntil, listeningSince: nil))
    }

    func testStillPhoneWithSmallGNoiseIsNotWalking() {
        var clock = 1_000.0
        let walking = Walking(now: { clock })
        for index in 0..<100 {
            let time = 1_000 + Double(index) * 0.05
            clock = time
            let g = 1.0 + 0.01 * sin(2 * Double.pi * 2 * (time - 1_000))
            walking.add(g, at: time)
        }
        XCTAssertEqual(walking.walkingUntil, 0)
        XCTAssertFalse(
            Movement.isMoving(at: clock, walkingUntil: walking.walkingUntil, listeningSince: nil))
    }

    func testFastPollDecision() {
        XCTAssertTrue(
            Movement.shouldFastPoll(moving: true, measuring: false, inBackground: true, unlocked: true),
            "walking in the background uses fast reads")
        XCTAssertFalse(
            Movement.shouldFastPoll(moving: true, measuring: false, inBackground: true, unlocked: false),
            "locked data stops fast reads")
        XCTAssertTrue(
            Movement.shouldFastPoll(moving: false, measuring: true, inBackground: false, unlocked: true),
            "measuring in front uses fast reads")
        XCTAssertFalse(
            Movement.shouldFastPoll(moving: false, measuring: true, inBackground: true, unlocked: true),
            "leaving the app stops measuring reads")
        XCTAssertFalse(
            Movement.shouldFastPoll(moving: false, measuring: true, inBackground: false, unlocked: false),
            "locked data stops measuring reads")
        XCTAssertTrue(
            Movement.shouldFastPoll(moving: true, measuring: false, inBackground: false, unlocked: true))
        XCTAssertTrue(
            Movement.shouldFastPoll(moving: true, measuring: true, inBackground: true, unlocked: true))
        XCTAssertFalse(
            Movement.shouldFastPoll(moving: false, measuring: false, inBackground: false, unlocked: true))
    }
}
