import CoreMotion
import Foundation

/// The first ten seconds after listening starts count as moving, like the walking hold in `Guard.kt`.
enum Movement {
    static let startWindow = 10.0

    static func isMoving(
        at time: TimeInterval, walkingUntil: TimeInterval, listeningSince: TimeInterval?
    ) -> Bool {
        if time < walkingUntil { return true }
        if let listeningSince, time - listeningSince < startWindow { return true }
        return false
    }

    /// Whether to make the fast RSSI requests now. Locked data disables them. Measuring is only
    /// quick while the app is in front; walking is quick in the background too.
    static func shouldFastPoll(
        moving: Bool, measuring: Bool, inBackground: Bool, unlocked: Bool
    ) -> Bool {
        guard unlocked else { return false }
        return moving || (measuring && !inBackground)
    }
}

/// Detects walking from the raw accelerometer's variance over the last second.
///
/// `CMMotionManager` needs no permission prompt, unlike `CMMotionActivityManager` and `CMPedometer`.
final class Walking {
    private let manager = CMMotionManager()
    private let now: () -> TimeInterval
    private var magnitudes = [Double](repeating: 0, count: 128)
    private var times = [Double](repeating: 0, count: 128)
    private var head = 0
    private var count = 0

    /// Set on the main thread while walking and for five seconds after the last movement.
    private(set) var walkingUntil: TimeInterval = 0

    private static let window = 1.0
    private static let hold = 5.0
    /// `CoreMotion` reports acceleration in g; Android's 0.8 threshold is in m/s².
    private static let threshold = 0.8
    private static let gravity = 9.80665

    init(
        now: @escaping () -> TimeInterval = {
            TimeInterval(clock_gettime_nsec_np(CLOCK_MONOTONIC)) / 1e9
        }
    ) {
        self.now = now
    }

    func start() {
        guard manager.isAccelerometerAvailable, !manager.isAccelerometerActive else { return }
        manager.accelerometerUpdateInterval = 0.05
        manager.startAccelerometerUpdates(to: .main) { [weak self] data, _ in
            guard let self, let data else { return }
            let a = data.acceleration
            let magnitude = sqrt(a.x * a.x + a.y * a.y + a.z * a.z)
            self.add(magnitude, at: data.timestamp)
        }
    }

    func stop() {
        manager.stopAccelerometerUpdates()
    }

    /// Adds one accelerometer sample, with `magnitudeG` in g as Core Motion reports it.
    /// `timestamp` is seconds on the sample clock.
    func add(_ magnitudeG: Double, at timestamp: Double) {
        let magnitude = magnitudeG * Self.gravity
        magnitudes[head] = magnitude
        times[head] = timestamp
        head = (head + 1) % magnitudes.count
        if count < magnitudes.count { count += 1 }

        var n = 0
        var sum = 0.0
        var squares = 0.0
        for index in 0..<count {
            let sample = (head - 1 - index + magnitudes.count) % magnitudes.count
            if timestamp - times[sample] > Self.window { break }
            let value = magnitudes[sample]
            sum += value
            squares += value * value
            n += 1
        }
        guard n >= 2 else { return }
        let mean = sum / Double(n)
        let variance = max(0, squares / Double(n) - mean * mean)
        if sqrt(variance) > Self.threshold {
            walkingUntil = now() + Self.hold
        }
    }
}
