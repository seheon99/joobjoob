import Foundation

@testable import Joobjoob

func feedArticle(_ number: Int, kind: String = "rss", feedID: UUID? = nil) -> String {
    let feed = feedID.map { #","feedId":"\#($0.uuidString)""# } ?? ""
    return """
        {"id":"\(articleID(number).uuidString)","title":"Article \(number)","url":"https://a.test/\(number)",
         "ad":false,"source":{"kind":"\(kind)","title":"Source"\(feed)}}
        """
}

func feed(_ articles: [String]) -> Reply {
    .ok(#"{"articles":[\#(articles.joined(separator: ","))]}"#)
}

func stateRoute(_ number: Int) -> String { "PUT /v1/articles/\(articleID(number).uuidString)/state" }

func stored(_ number: Int, _ state: String, at changedAt: String = "2026-12-20T09:00:00Z") -> Reply {
    .ok(#"{"articleId":"\#(articleID(number).uuidString)","state":"\#(state)","changedAt":"\#(changedAt)"}"#)
}

/// A launched app with its Feed session, whose server holds a Feed of articles 1, 2 and 3 and accepts every write.
@MainActor
struct FeedHarness {
    let app: Harness
    let session: FeedSession

    var server: FakeServer { app.server }
    /// The numbers of the articles on screen.
    var ids: [Int]? {
        session.articles?.map { article in (1...9).first { articleID($0) == article.id }! }
    }

    /// `launched` says how long the launch lasts: by default until every request is over.
    init(
        _ articles: [String] = (1...3).map { feedArticle($0) }, prepare: (FakeServer) -> Void = { _ in },
        launched: (Harness) async -> Void = { await $0.coordinator.settled() }
    ) async throws {
        app = try Harness()
        app.server["GET /v1/feed"] = feed(articles)
        for number in 1...3 {
            app.server[stateRoute(number)] = stored(number, "PICKED")
        }
        prepare(app.server)
        session = FeedSession(sync: app.coordinator)
        app.coordinator.start()
        await launched(app)
    }

    func foreground() async { await app.foreground() }

    /// The states written for an article, in the order they were sent.
    func states(of number: Int) -> [String] {
        (server.bodies[stateRoute(number)] ?? []).map { body in
            ["RECEIVED", "PICKED", "DISCARDED"].first { body.contains($0) } ?? body
        }
    }
}

/// Holds requests to a route until the test lets them go, as an answer or a lost connection.
@MainActor
final class WriteGate {
    private var waiting: [CheckedContinuation<Void, any Error>] = []

    var held: Int { waiting.count }

    func hold() async throws {
        try await withCheckedThrowingContinuation { waiting.append($0) }
    }

    /// Waits until `count` requests are held, then lets every other task run, so that no more are on their way.
    func arrivals(_ count: Int) async {
        while waiting.count < count {
            await Task.yield()
        }
        for _ in 1...100 {
            await Task.yield()
        }
    }

    func answer(_ index: Int = 0) {
        waiting.remove(at: index).resume()
    }

    func drop(_ index: Int = 0) {
        waiting.remove(at: index).resume(throwing: URLError(.networkConnectionLost))
    }
}

extension FeedHarness {
    /// From now on, state writes wait for the test.
    func holdWrites() -> WriteGate {
        let gate = WriteGate()
        server.before = { route in
            if route.hasSuffix("/state") { try await gate.hold() }
        }
        return gate
    }
}

extension FeedHarness {
    /// The 보관함 as stored.
    func library() throws -> [Article] {
        try app.all(Article.self).sorted { $0.url < $1.url }
    }
}
