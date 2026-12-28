import AppKit
import CoreBluetooth
import DeskmateKit
import IOBluetooth

/// Tells phones that this Mac is near, over Bluetooth LE. See `docs/protocol.md`.
final class Broadcaster: NSObject, ObservableObject, CBPeripheralManagerDelegate {
    enum Status { case starting, broadcasting, paused, bluetoothOff, notAllowed, failed }

    @Published private(set) var status = Status.starting
    @Published var isEnabled = true { didSet { restart() } }

    private var manager: CBPeripheralManager!
    private var isAsleep = false { didSet { restart() } }
    private var activity: NSObjectProtocol?

    /// Wakes the iPhones that listen. Android phones read the advertisement and need no heartbeat.
    private var heartbeat: CBMutableCharacteristic?
    private var beats: UInt8 = 0
    private var timer: Timer?

    override init() {
        super.init()
        // Without this, App Nap can suspend a menu bar app and stop the broadcast.
        activity = ProcessInfo.processInfo.beginActivity(
            options: .userInitiatedAllowingIdleSystemSleep, reason: "Broadcasting to your phone")
        manager = CBPeripheralManager(delegate: self, queue: .main)

        let workspace = NSWorkspace.shared.notificationCenter
        workspace.addObserver(forName: NSWorkspace.willSleepNotification, object: nil, queue: .main) { [unowned self] _ in
            isAsleep = true
        }
        workspace.addObserver(forName: NSWorkspace.didWakeNotification, object: nil, queue: .main) { [unowned self] _ in
            isAsleep = false
        }
    }

    /// Starts over with whatever should be on the air now.
    ///
    /// A Mac cannot end a phone's connection. Taking the service away is what tells a connected iPhone
    /// that Deskmate stopped, so this also runs before the Mac goes to sleep.
    private func restart() {
        timer?.invalidate()
        timer = nil
        if manager.state == .poweredOn {
            manager.stopAdvertising()
            manager.removeAllServices()
        }
        guard isEnabled, !isAsleep else { return status = .paused }
        switch manager.state {
        case .poweredOn: break
        case .unauthorized: return status = .notAllowed
        case .poweredOff: return status = .bluetoothOff
        case .unsupported: return status = .failed
        default: return status = .starting
        }
        guard let address = IOBluetoothHostController.default()?.addressAsString(),
            let id = Beacon.service(address: address)
        else { return status = .failed }

        // macOS does not let an app change what it published, so this makes everything anew.
        let heartbeat = CBMutableCharacteristic(
            type: Beacon.heartbeat, properties: .notify, value: nil, permissions: .readable)
        let name = CBMutableCharacteristic(
            type: Beacon.name, properties: .read, value: Data((Host.current().localizedName ?? "Mac").utf8),
            permissions: .readable)
        let service = CBMutableService(type: id, primary: true)
        service.characteristics = [heartbeat, name]
        self.heartbeat = heartbeat
        status = .starting
        manager.add(service)
    }

    func peripheralManagerDidUpdateState(_ manager: CBPeripheralManager) { restart() }

    func peripheralManager(_ manager: CBPeripheralManager, didAdd service: CBService, error: Error?) {
        guard error == nil else { return status = .failed }
        // Pausing may have won the race.
        guard isEnabled, !isAsleep else { return }
        manager.startAdvertising([CBAdvertisementDataServiceUUIDsKey: [service.uuid]])
    }

    func peripheralManagerDidStartAdvertising(_ manager: CBPeripheralManager, error: Error?) {
        status = error == nil ? .broadcasting : .failed
    }

    // MARK: Heartbeat

    func peripheralManager(
        _ manager: CBPeripheralManager, central: CBCentral, didSubscribeTo characteristic: CBCharacteristic
    ) {
        guard timer == nil else { return }
        timer = .scheduledTimer(withTimeInterval: 2, repeats: true) { [unowned self] _ in
            guard let heartbeat else { return }
            beats &+= 1
            manager.updateValue(Data([beats]), for: heartbeat, onSubscribedCentrals: nil)
        }
    }

    func peripheralManager(
        _ manager: CBPeripheralManager, central: CBCentral, didUnsubscribeFrom characteristic: CBCharacteristic
    ) {
        guard heartbeat?.subscribedCentrals?.isEmpty != false else { return }
        timer?.invalidate()
        timer = nil
    }
}
