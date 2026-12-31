import Foundation

/// Stable local store key derived losslessly from the server's 64-bit User ID.
enum UserIdentifier {
    static func localID(_ id: Int64) -> UUID {
        let value = UInt64(bitPattern: id)
        let bytes = (0..<8).map { UInt8(truncatingIfNeeded: value >> (56 - $0 * 8)) }
        return UUID(uuid: (
            bytes[0], bytes[1], bytes[2], bytes[3], bytes[4], bytes[5], bytes[6], bytes[7],
            0x4a, 0x4f, 0x4f, 0x42, 0x4a, 0x4f, 0x4f, 0x42
        ))
    }
}
