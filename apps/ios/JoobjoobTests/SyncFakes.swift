import Foundation
import HTTPTypes
import OpenAPIRuntime
import SwiftData

@testable import Joobjoob

struct Reply: Sendable {
    var status = 200
    var json = ""
    var headers = HTTPFields()

    static func ok(_ json: String) -> Reply { Reply(json: json) }
    static func status(_ status: Int, retryAfter: String? = nil) -> Reply {
        var reply = Reply(status: status)
        reply.headers[.retryAfter] = retryAfter
        return reply
    }
}

/// The API as a transport. A route is "METHOD /path"; `replies` are used up in order and the last one repeats.
@MainActor
final class FakeServer: ClientTransport {
    var replies: [String: [Reply]] = emptyUser
    /// Awaited before a route answers, to hold a request in flight or to fail it.
    var before: (String) async throws -> Void = { _ in }
    private(set) var requests: [String] = []
    private(set) var tokens: Set<String> = []
    /// The latest request's authorization, by route.
    private(set) var authorization: [String: String] = [:]
    /// What each request with a body sent, by route.
    private(set) var bodies: [String: [String]] = [:]

    subscript(route: String) -> Reply {
        get { replies[route]![0] }
        set { replies[route] = [newValue] }
    }

    func count(_ route: String) -> Int { requests.count { $0 == route } }

    func send(_ request: HTTPRequest, body: HTTPBody?, baseURL: URL, operationID: String) async throws
        -> (HTTPResponse, HTTPBody?)
    {
        let route = "\(request.method.rawValue) \(request.path ?? "")"
        requests.append(route)
        tokens.insert(request.headerFields[.authorization] ?? "")
        authorization[route] = request.headerFields[.authorization]
        if let body {
            bodies[route, default: []].append(try await String(collecting: body, upTo: 10_000))
        }
        try await before(route)
        guard var queue = replies[route] else { throw URLError(.unsupportedURL) }
        let reply = queue.count > 1 ? queue.removeFirst() : queue[0]
        replies[route] = queue
        var headers = reply.headers
        if headers[.contentType] == nil, !reply.json.isEmpty { headers[.contentType] = "application/json" }
        return (
            HTTPResponse(status: .init(code: reply.status), headerFields: headers),
            reply.json.isEmpty ? nil : HTTPBody(reply.json)
        )
    }
}

let emptyUser: [String: [Reply]] = [
    "GET /v1/library": [.ok(#"{"picked":[],"read":[],"discarded":[]}"#)],
    "GET /v1/subscriptions": [.ok(#"{"subscriptions":[]}"#)],
    "GET /v1/rss-subscriptions": [.ok(#"{"subscriptions":[]}"#)],
    "GET /v1/mail": [.ok(#"{"mails":[]}"#)],
    "GET /v1/newsletters": [.ok(#"{"newsletters":[]}"#)],
    "GET /v1/rss-catalog": [.ok(#"{"feeds":[]}"#)],
    "GET /v1/identities": [.ok(#"{"identities":[]}"#)],
    "GET /v1/me": [.ok(#"{"id":"0193a5b0-0000-7000-8000-0000000000aa","linked":false}"#)],
]

@MainActor
final class FakePathMonitor: PathMonitor {
    var isOnline = true
    private var onChange: (@MainActor (Bool) -> Void)?

    func start(_ onChange: @escaping @MainActor (Bool) -> Void) {
        self.onChange = onChange
        onChange(isOnline)
    }

    func stop() { onChange = nil }

    func set(_ online: Bool) {
        isOnline = online
        onChange?(online)
    }
}

/// Sleeping takes no time: it moves `now` on and records how long was asked for.
@MainActor
final class FakeClock: SyncClock {
    var now = Date(timeIntervalSince1970: 1_796_115_600)
    private(set) var sleeps: [TimeInterval] = []
    var onSleep: () -> Void = {}

    func sleep(seconds: TimeInterval) async throws {
        sleeps.append(seconds)
        now += seconds
        onSleep()
        try Task.checkCancellation()
    }
}

@MainActor
struct Harness {
    let server = FakeServer()
    let path = FakePathMonitor()
    let clock = FakeClock()
    let store: ModelContainer
    let coordinator: SyncCoordinator

    init() throws {
        store = try UserStores.inMemory()
        coordinator = SyncCoordinator(
            baseURL: baseURL, token: "secret", store: store, transport: server, pathMonitor: path, clock: clock,
            jitter: { 1 })
    }

    /// The app's launch, until every request it caused is over.
    func launch() async {
        coordinator.start()
        await coordinator.settled()
    }

    func foreground() async {
        coordinator.foreground()
        await coordinator.settled()
    }

    func all<Model: PersistentModel>(_: Model.Type) throws -> [Model] {
        try store.mainContext.fetch(FetchDescriptor<Model>())
    }
}

func article(
    _ number: Int, kind: String = "rss", title: String = "Title", decidedAt: String = "2026-12-01T09:00:00Z",
    sourceImage: String? = nil
) -> String {
    let image = sourceImage.map { #","imageUrl":"\#($0)""# } ?? ""
    return """
        {"id":"\(articleID(number).uuidString)","title":"\(title)","url":"https://a.test/\(number)","ad":false,
         "source":{"kind":"\(kind)","title":"Source"\(image)},"decidedAt":"\(decidedAt)"}
        """
}

func articleID(_ number: Int) -> UUID {
    UUID(uuidString: "0193a5b0-0000-7000-8000-\(String(format: "%012d", number))")!
}

func letterRoute(_ number: Int) -> String { "GET /v1/articles/\(articleID(number).uuidString)/letter" }

func library(picked: [String] = [], read: [String] = [], discarded: [String] = []) -> Reply {
    .ok("""
        {"picked":[\(picked.joined(separator: ","))],"read":[\(read.joined(separator: ","))],
         "discarded":[\(discarded.joined(separator: ","))]}
        """)
}
