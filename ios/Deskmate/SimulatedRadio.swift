#if targetEnvironment(simulator)
import CoreBluetooth

/// Stands in for Bluetooth, which the simulator lacks: a MacBook Pro that you sit next to for 20
/// seconds, walk away from for 30, and so on.
///
/// Launch with `-signal 72` to stay at -72 dBm, or with `-signal off` to turn Bluetooth off.
final class SimulatedRadio: Radio {
    private let mac = Computer(id: "DE5C3A7E-6B1D-4F0A-9C27-5C9BA6001122", name: "MacBook Pro")
    private let signal = UserDefaults.standard.string(forKey: "signal")
    private var beats = 0
    private var timer: Timer?
    private var isOn = false

    override func start() {
        guard timer == nil else { return }
        if signal == "off" { return onState(.off) }
        isOn = true
        onState(.on)
        timer = .scheduledTimer(withTimeInterval: 2, repeats: true) { [unowned self] _ in
            beats += 1
            if isSearching { onFound(mac) }
            guard isSearching || linked.contains(mac.service) else { return }
            onSignal(mac.service, reading())
        }
    }

    override func readSignals() -> Bool {
        guard isOn, linked.contains(mac.service) else { return false }
        let value = reading()
        DispatchQueue.main.async { [weak self] in
            guard let self else { return }
            self.onSignal(self.mac.service, value)
        }
        return true
    }

    private func reading() -> Int {
        let walk = beats % 25 < 10 ? -52 : -90
        return (signal.flatMap(Int.init).map(-) ?? walk) + .random(in: -3...3)
    }
}
#endif
