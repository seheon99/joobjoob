import Foundation
import SwiftData

@testable import Joobjoob

@MainActor
final class FakeCredentials: CredentialStore {
    var credential: Credential?

    init(_ credential: Credential? = nil) { self.credential = credential }

    func load() throws -> Credential? { credential }
    func save(_ credential: Credential) throws { self.credential = credential }
    func clear() throws { credential = nil }
}

let guestID = UUID(uuidString: "0193a5b0-0000-7000-8000-0000000000aa")!
let accountID = UUID(uuidString: "0193a5b0-0000-7000-8000-0000000000bb")!

func me(_ id: UUID, linked: Bool = false) -> Reply {
    .ok(#"{"id":"\#(id.uuidString)","linked":\#(linked)}"#)
}

func token(_ value: String, status: Int = 200) -> Reply {
    Reply(status: status, json: #"{"token":"\#(value)"}"#)
}

func problem(_ status: Int, _ detail: String) -> Reply {
    var reply = Reply(status: status, json: #"{"status":\#(status),"detail":"\#(detail)"}"#)
    reply.headers[.contentType] = "application/problem+json"
    return reply
}

/// The app's session over a fake API and Keychain, with real store files in a directory of its own.
@MainActor
struct SessionHarness {
    let server = FakeServer()
    let path = FakePathMonitor()
    let credentials: FakeCredentials
    let stores = UserStores(directory: URL.temporaryDirectory.appending(path: UUID().uuidString))
    let defaults: UserDefaults
    let session: AppSession

    init(signedIn credential: Credential? = nil, defaults: UserDefaults = UserDefaults(suiteName: UUID().uuidString)!) {
        self.defaults = defaults
        server.replies["GET /v1/feed"] = [.ok(#"{"articles":[]}"#)]
        server.replies["POST /v1/guest-tokens"] = [token("guest-token", status: 201)]
        let credentials = FakeCredentials(credential)
        self.credentials = credentials
        let path = path
        session = AppSession(
            baseURL: baseURL, credentials: credentials, stores: stores, defaults: defaults, transport: server,
            pathMonitor: { path }, clock: FakeClock())
    }

    var user: UserSession? {
        if case .signedIn(let user) = session.phase { user } else { nil }
    }

    var isSignedOut: Bool {
        if case .signedOut = session.phase { true } else { false }
    }

    /// The users with a store file on disk.
    var storedUsers: Set<String> {
        Set((try? FileManager.default.contentsOfDirectory(atPath: stores.directory.path)) ?? [])
    }

    func settle() async {
        await user?.sync.settled()
    }

    /// Lets work started by an observation run until `condition` holds.
    func wait(until condition: () -> Bool) async {
        for _ in 0..<500 where !condition() {
            try? await Task.sleep(for: .milliseconds(10))
        }
    }
}
