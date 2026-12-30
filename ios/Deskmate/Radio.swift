import CoreBluetooth
import DeskmateKit

/// A computer that runs Deskmate. iOS never shows its Bluetooth address, so the phone remembers its
/// service instead.
struct Computer: Codable, Identifiable, Hashable {
    let id: String
    var name: String

    var service: CBUUID { CBUUID(string: id) }
}

/// Stays connected to the linked computers and reads their signal strength on every heartbeat, which
/// also works while the phone is in a pocket.
///
/// iOS suspends the app there. A heartbeat, a lost connection and a computer that comes back each
/// wake it for a few seconds, and relaunch it when iOS had removed it from memory.
class Radio: NSObject, CBCentralManagerDelegate, CBPeripheralDelegate {
    enum State { case starting, on, off, notAllowed }

    var onState: (State) -> Void = { _ in }
    var onSignal: (CBUUID, Int) -> Void = { _, _ in }
    /// A linked computer's Deskmate service went away, was heard again, or was unlinked.
    var onStopped: () -> Void = {}
    /// A linked computer is out of range or stopped its Deskmate.
    var onLost: () -> Void = {}
    /// A computer told its name, while `isSearching`.
    var onFound: (Computer) -> Void = { _ in }

    var linked: Set<CBUUID> = [] {
        didSet {
            if linked != oldValue {
                let kept = stopped.intersection(linked)
                if kept != stopped {
                    stopped = kept
                    onStopped()
                }
                search()
            }
        }
    }
    /// Also looks for computers that are not linked. iOS allows that only while the app is open.
    var isSearching = false { didSet { if isSearching != oldValue { search() } } }

    /// Linked computers whose Deskmate service went away since they were last heard.
    private(set) var stopped: Set<CBUUID> = []

    private var central: CBCentralManager?
    private var computers: [CBUUID: CBPeripheral] = [:]
    /// Connections iOS kept while the app was gone. Their services tell which computer each one is.
    private var restored: [CBPeripheral] = []

    /// Asks for permission to use Bluetooth the first time.
    func start() {
        guard central == nil else { return }
        central = CBCentralManager(
            delegate: self, queue: .main, options: [CBCentralManagerOptionRestoreIdentifierKey: "radio"])
    }

    private var isOn: Bool { central?.state == .poweredOn }

    /// Records that a linked computer's Deskmate service went away.
    func serviceStopped(_ id: CBUUID) {
        guard linked.contains(id), stopped.insert(id).inserted else { return }
        onStopped()
    }

    /// Records a valid signal reading. Hearing a computer clears its stopped state.
    func signalHeard(_ id: CBUUID, dbm: Int) {
        if stopped.remove(id) != nil { onStopped() }
        onSignal(id, dbm)
    }

    /// Asks connected linked computers for a fresh signal strength. Returns whether any request was
    /// made. The heartbeat still calls `readRSSI` every two seconds on its own.
    @discardableResult
    func readSignals() -> Bool {
        var asked = false
        for (id, computer) in computers where linked.contains(id) && computer.state == .connected {
            computer.readRSSI()
            asked = true
        }
        return asked
    }

    /// Looks for the computers that are not connected. Computers change their Bluetooth address every
    /// few minutes, so only a scan for the service is sure to find one again.
    private func search() {
        guard let central, isOn else { return }
        for (id, computer) in computers where !linked.contains(id) && !isSearching {
            computers[id] = nil
            central.cancelPeripheralConnection(computer)
        }
        let missing = linked.filter { computers[$0]?.state != .connected }
        // A new scan reports computers again that the last one already found.
        central.stopScan()
        if isSearching {
            central.scanForPeripherals(withServices: nil)
        } else if !missing.isEmpty {
            central.scanForPeripherals(withServices: Array(missing))
        }
    }

    private func connect(_ computer: CBPeripheral) {
        computer.delegate = self
        // This waits as long as it takes, also in the background.
        central?.connect(computer)
    }

    private func id(of computer: CBPeripheral) -> CBUUID? { computers.first { $0.value == computer }?.key }

    // MARK: Finding and losing computers

    func centralManager(_ central: CBCentralManager, willRestoreState state: [String: Any]) {
        restored = state[CBCentralManagerRestoredStatePeripheralsKey] as? [CBPeripheral] ?? []
        restored.forEach { $0.delegate = self }
    }

    func centralManagerDidUpdateState(_ central: CBCentralManager) {
        switch central.state {
        case .poweredOn:
            onState(.on)
            for computer in restored {
                if computer.state == .connected { computer.discoverServices(nil) } else { connect(computer) }
            }
            search()
        case .unauthorized: onState(.notAllowed)
        case .unknown, .resetting: onState(.starting)
        default:
            // Turning Bluetooth off ends every connection without another word.
            (computers, restored) = ([:], [])
            onState(.off)
        }
    }

    func centralManager(
        _ central: CBCentralManager, didDiscover computer: CBPeripheral, advertisementData: [String: Any], rssi: NSNumber
    ) {
        let services = advertisementData[CBAdvertisementDataServiceUUIDsKey] as? [CBUUID] ?? []
        guard let id = services.first(where: Beacon.isService), linked.contains(id) || isSearching else { return }
        if let known = computers[id] {
            if known.state == .connected || (known == computer && known.state == .connecting) { return }
            if known != computer { central.cancelPeripheralConnection(known) }
        }
        computers[id] = computer
        connect(computer)
    }

    func centralManager(_ central: CBCentralManager, didConnect computer: CBPeripheral) {
        computer.discoverServices(nil)
        search()
    }

    func centralManager(_ central: CBCentralManager, didFailToConnect computer: CBPeripheral, error: Error?) {
        search()
    }

    func centralManager(_ central: CBCentralManager, didDisconnectPeripheral computer: CBPeripheral, error: Error?) {
        guard let id = id(of: computer) else { return }
        if linked.contains(id) {
            onLost()
            // The fastest way back while the computer keeps its address. The scan covers the rest.
            connect(computer)
        }
        search()
    }

    /// Ends a connection to a computer whose Deskmate stopped. A computer cannot end it on its own.
    private func hangUp(_ computer: CBPeripheral) {
        restored.removeAll { $0 == computer }
        if let id = id(of: computer) {
            computers[id] = nil
            if linked.contains(id) { onLost() }
        }
        central?.cancelPeripheralConnection(computer)
        search()
    }

    // MARK: Talking to one computer

    func peripheral(_ computer: CBPeripheral, didDiscoverServices error: Error?) {
        if error != nil { return hangUp(computer) }
        guard let service = computer.services?.first(where: { Beacon.isService($0.uuid) }) else {
            if let id = id(of: computer) { serviceStopped(id) }
            return hangUp(computer)
        }
        restored.removeAll { $0 == computer }
        computers[service.uuid] = computer
        computer.discoverCharacteristics([Beacon.heartbeat, Beacon.name], for: service)
    }

    func peripheral(_ computer: CBPeripheral, didModifyServices gone: [CBService]) {
        guard let service = gone.first(where: { Beacon.isService($0.uuid) }) else { return }
        serviceStopped(service.uuid)
        hangUp(computer)
    }

    func peripheral(_ computer: CBPeripheral, didDiscoverCharacteristicsFor service: CBService, error: Error?) {
        for characteristic in service.characteristics ?? [] {
            switch characteristic.uuid {
            case Beacon.heartbeat: computer.setNotifyValue(true, for: characteristic)
            case Beacon.name: computer.readValue(for: characteristic)
            default: break
            }
        }
    }

    func peripheral(_ computer: CBPeripheral, didUpdateValueFor characteristic: CBCharacteristic, error: Error?) {
        switch characteristic.uuid {
        case Beacon.heartbeat: computer.readRSSI()
        case Beacon.name:
            guard let id = id(of: computer), let name = characteristic.value else { return }
            onFound(Computer(id: id.uuidString, name: String(decoding: name, as: UTF8.self)))
        default: break
        }
    }

    func peripheral(_ computer: CBPeripheral, didReadRSSI rssi: NSNumber, error: Error?) {
        // 127 means the radio could not measure it.
        guard error == nil, rssi.intValue < 0, let id = id(of: computer) else { return }
        signalHeard(id, dbm: rssi.intValue)
    }
}
