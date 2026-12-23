import Foundation
import Testing

@testable import Joobjoob

@MainActor
struct CredentialTests {
    @Test func theKeychainKeepsReplacesAndForgetsTheCredential() throws {
        let credentials = KeychainCredentials(service: "tests.\(UUID().uuidString)")
        #expect(try credentials.load() == nil)

        try credentials.save(Credential(token: "first"))
        try credentials.save(Credential(token: "second", userID: accountID))

        #expect(try credentials.load() == Credential(token: "second", userID: accountID))
        try credentials.clear()
        #expect(try credentials.load() == nil)
        try credentials.clear()
    }
}
