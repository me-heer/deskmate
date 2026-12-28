import CoreBluetooth

/// The Bluetooth names of a computer that runs Deskmate. See `docs/protocol.md`.
public enum Beacon {
    /// Notifies every 2 seconds, which wakes a phone in a pocket so it can read the signal strength.
    public static let heartbeat = CBUUID(string: "DE5C3A7E-6B1D-4F0B-9C27-000000000000")
    /// The computer's name, UTF-8.
    public static let name = CBUUID(string: "DE5C3A7E-6B1D-4F0C-9C27-000000000000")

    private static let prefix = "DE5C3A7E-6B1D-4F0A-9C27-"

    /// The service of the computer with this Bluetooth address, in any common notation.
    public static func service(address: String) -> CBUUID? {
        let digits = address.filter(\.isHexDigit)
        return digits.count == 12 ? CBUUID(string: prefix + digits) : nil
    }

    public static func isService(_ uuid: CBUUID) -> Bool { uuid.uuidString.hasPrefix(prefix) }
}
