import Foundation
import Security

/// The session's Bearer token and whose it is. `userID` is nil until the API has been asked.
struct Credential: Codable, Equatable {
    var token: String
    var userID: UUID?
    /// Exact API User ID. Kept as Int64 rather than a floating point value.
    var serverUserID: Int64? = nil
}

@MainActor
protocol CredentialStore {
    /// Nil when there is none; throws when it can't be read now, as before the device's first unlock.
    func load() throws -> Credential?
    func save(_ credential: Credential) throws
    func clear() throws
}

struct KeychainCredentials: CredentialStore {
    struct Failure: Error {
        let status: OSStatus
    }

    var service = "kr.seheon.joobjoob.session"

    private var item: [CFString: Any] {
        [kSecClass: kSecClassGenericPassword, kSecAttrService: service, kSecAttrAccount: "credential"]
    }

    func load() throws -> Credential? {
        var query = item
        query[kSecReturnData] = true
        var found: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &found)
        if status == errSecItemNotFound { return nil }
        guard status == errSecSuccess, let data = found as? Data else { throw Failure(status: status) }
        // An item that can't be read is as good as none.
        return try? JSONDecoder().decode(Credential.self, from: data)
    }

    func save(_ credential: Credential) throws {
        // This device only: a backup restored elsewhere doesn't carry the session with it.
        let values: [CFString: Any] = [
            kSecValueData: try JSONEncoder().encode(credential),
            kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ]
        var status = SecItemUpdate(item as CFDictionary, values as CFDictionary)
        if status == errSecItemNotFound {
            status = SecItemAdd(item.merging(values) { $1 } as CFDictionary, nil)
        }
        guard status == errSecSuccess else { throw Failure(status: status) }
    }

    func clear() throws {
        let status = SecItemDelete(item as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else { throw Failure(status: status) }
    }
}
