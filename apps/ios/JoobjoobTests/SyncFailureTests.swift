import Foundation
import SwiftData
import Testing

@testable import Joobjoob

@MainActor
struct SyncFailureTests {
    @Test(arguments: [502, 503, 504])
    func aGatewayErrorMeansTheServerIsUnreachable(status: Int) async throws {
        let app = try Harness()
        app.server["GET /v1/library"] = .status(status)

        await app.launch()

        #expect(app.coordinator.failure(of: .library) == .serverUnreachable)
        #expect(app.coordinator.failure(of: .account) == nil)
    }

    @Test func aTransportErrorMeansTheServerIsUnreachable() async throws {
        let app = try Harness()
        app.server.before = { _ in throw URLError(.cannotConnectToHost) }

        await app.launch()

        let stored: [SyncDataset] = [.library, .subscriptions, .catalogs, .account]
        #expect(stored.allSatisfy { app.coordinator.failure(of: $0) == .serverUnreachable })
        #expect(app.coordinator.outage == .serverUnreachable)
    }

    @Test(arguments: [Reply.status(400), .status(404), .status(500), .ok("{}"), .ok("not JSON")])
    func anyOtherErrorOrAnUnreadableAnswerMeansTheUpdateFailed(reply: Reply) async throws {
        let app = try Harness()
        app.server["GET /v1/library"] = reply

        await app.launch()

        #expect(app.coordinator.failure(of: .library) == .updateFailed)
        #expect(app.coordinator.outage == nil)
    }

    @Test func aFailedSyncLeavesTheStoredDataUntouched() async throws {
        let app = try Harness()
        app.store.mainContext.insert(
            Article(
                id: articleID(1), title: "Kept", url: "https://a.test", sourceKind: .newsletter,
                isDiscarded: false, decidedAt: app.clock.now, letterText: nil))
        try app.store.mainContext.save()
        app.server["GET /v1/library"] = library(picked: [article(2, kind: "newsletter")])
        app.server[letterRoute(2)] = .status(503)

        await app.launch()

        #expect(try app.all(Article.self).map(\.title) == ["Kept"])
        #expect(try app.all(SyncRecord.self).allSatisfy { $0.dataset != "library" })
        #expect(app.coordinator.failure(of: .library) == .serverUnreachable)
    }

    @Test(arguments: [500, 400])
    func aLetterTheServerFailsOnLeavesTheArticlesSyncedWithoutIt(status: Int) async throws {
        let app = try Harness()
        app.server["GET /v1/library"] = library(picked: [
            article(1, kind: "newsletter"), article(2, kind: "newsletter"),
        ])
        app.server[letterRoute(1)] = .status(status)
        app.server[letterRoute(2)] = .ok(#"{"text":"Two"}"#)

        await app.launch()

        #expect(app.coordinator.failure(of: .library) == nil)
        #expect(try app.all(Article.self).count == 2)
        #expect(try app.all(Article.self).compactMap(\.letterText) == ["Two"])
        #expect(app.server.count("GET /v1/library") == 1)

        // The next process asks for the one that was missed, and no other.
        app.server[letterRoute(1)] = .ok(#"{"text":"One"}"#)
        let next = SyncCoordinator(
            baseURL: baseURL, token: "secret", store: app.store, transport: app.server,
            pathMonitor: FakePathMonitor(), clock: app.clock, jitter: { 1 })
        next.start()
        await next.settled()

        #expect(try app.all(Article.self).compactMap(\.letterText).sorted() == ["One", "Two"])
        #expect(app.server.count(letterRoute(2)) == 1)
    }

    @Test(arguments: [401, 429, 502, 504])
    func aLetterRefusedForTheWholeSessionStillFailsTheSync(status: Int) async throws {
        let app = try Harness()
        app.server["GET /v1/library"] = library(picked: [article(1, kind: "newsletter")])
        app.server[letterRoute(1)] = .status(status)

        await app.launch()

        #expect(!app.coordinator.hasSynced(.library))
        #expect(try app.all(Article.self).isEmpty)
    }

    @Test func a401SignsOutAndNothingIsAskedAgain() async throws {
        let app = try Harness()
        for route in emptyUser.keys { app.server[route] = .status(401) }

        await app.launch()
        let requests = app.server.requests.count
        await app.foreground()

        #expect(app.coordinator.isSignedOut)
        #expect(app.clock.sleeps.isEmpty)
        #expect(app.server.requests.count == requests)
    }

    @Test func offlineNothingIsRequestedAndReconnectingSyncs() async throws {
        let app = try Harness()
        app.path.isOnline = false

        await app.launch()
        await app.foreground()

        #expect(app.server.requests.isEmpty)
        #expect(app.coordinator.outage == .offline)
        #expect(app.coordinator.failure(of: .library) == .offline)

        app.path.set(true)
        await app.coordinator.settled()

        #expect(app.coordinator.outage == nil)
        #expect(app.coordinator.failure(of: .library) == nil)
        #expect(app.server.count("GET /v1/library") == 1)
    }

    @Test func aCycleMakesThreeAttemptsWithExponentialBackoff() async throws {
        let app = try Harness()
        app.server["GET /v1/library"] = .status(500)

        await app.launch()

        #expect(app.server.count("GET /v1/library") == 3)
        #expect(app.clock.sleeps == [1, 2])

        await app.foreground()

        #expect(app.server.count("GET /v1/library") == 6)
    }

    @Test func theBackoffIsJittered() async throws {
        let server = FakeServer()
        server["GET /v1/library"] = .status(500)
        let clock = FakeClock()
        let coordinator = SyncCoordinator(
            baseURL: baseURL, token: "secret", store: try UserStores.inMemory(), transport: server,
            pathMonitor: FakePathMonitor(), clock: clock, jitter: { 1.5 })

        coordinator.start()
        await coordinator.settled()

        #expect(clock.sleeps == [1.5, 3])
    }

    @Test func anAttemptThatSucceedsEndsTheCycle() async throws {
        let app = try Harness()
        app.server.replies["GET /v1/library"] = [.status(503), library()]

        await app.launch()

        #expect(app.server.count("GET /v1/library") == 2)
        #expect(app.coordinator.failure(of: .library) == nil)
        #expect(app.coordinator.outage == nil)
    }

    @Test func goingOfflineSpendsNoMoreAttempts() async throws {
        let app = try Harness()
        app.server["GET /v1/library"] = .status(503)
        app.clock.onSleep = { app.path.set(false) }

        await app.launch()

        #expect(app.server.count("GET /v1/library") == 1)
        #expect(app.coordinator.failure(of: .library) == .offline)
    }

    @Test func triggersDuringACycleJoinIt() async throws {
        let app = try Harness()
        let gate = Gate()
        app.server.before = { route in
            if route == "GET /v1/library" { await gate.wait() }
        }

        app.coordinator.start()
        await gate.reached()
        app.coordinator.foreground()
        app.coordinator.retry(.library)
        #expect(app.coordinator.isSyncing(.library))
        gate.open()
        await app.coordinator.settled()

        #expect(app.server.count("GET /v1/library") == 1)
        #expect(!app.coordinator.isSyncing(.library))
    }

    /// The network came back while the last attempt, sent before it dropped, was still waiting to fail.
    @Test func aRecoveryDuringACycleThatFailsStartsAnother() async throws {
        let app = try Harness()
        app.server.replies["GET /v1/library"] = [.status(503), .status(503), .status(503), library()]
        var attempts = 0
        app.server.before = { route in
            guard route == "GET /v1/library" else { return }
            attempts += 1
            if attempts == 3 {
                app.path.set(false)
                app.path.set(true)
            }
        }

        await app.launch()

        #expect(app.server.count("GET /v1/library") == 4)
        #expect(app.coordinator.failure(of: .library) == nil)
    }

    @Test func a429WaitsAsLongAsRetryAfterSays() async throws {
        let app = try Harness()
        app.server.replies["GET /v1/library"] = [.status(429, retryAfter: "60"), library()]

        await app.launch()

        #expect(app.clock.sleeps == [60])
        #expect(app.coordinator.failure(of: .library) == nil)
        #expect(app.coordinator.blockedUntil == nil)
    }

    /// 2026-12-01 09:00:00 GMT is the fake clock's start.
    @Test func retryAfterMayBeADate() async throws {
        let app = try Harness()
        app.server.replies["GET /v1/library"] = [
            .status(429, retryAfter: "Tue, 01 Dec 2026 09:00:30 GMT"), library(),
        ]

        await app.launch()

        #expect(app.clock.sleeps == [30])
    }

    @Test func a429WithoutRetryAfterBacksOff() async throws {
        let app = try Harness()
        app.server["GET /v1/library"] = .status(429)

        await app.launch()

        #expect(app.clock.sleeps == [1, 2])
        #expect(app.coordinator.failure(of: .library) == .updateFailed)
    }

    @Test func aWaitOverAMinuteBlocksEveryTriggerUntilItPasses() async throws {
        let app = try Harness()
        app.server.replies["GET /v1/library"] = [.status(429, retryAfter: "61"), library()]
        let deadline = app.clock.now + 61

        await app.launch()

        #expect(app.server.count("GET /v1/library") == 1)
        #expect(app.coordinator.blockedUntil == deadline)
        #expect(app.coordinator.failure(of: .library) == .updateFailed)

        app.clock.now = deadline - 1
        await app.foreground()
        app.path.set(false)
        app.path.set(true)
        app.coordinator.retry(.library)
        await app.coordinator.settled()

        #expect(app.server.count("GET /v1/library") == 1)

        app.clock.now = deadline
        app.coordinator.retry(.library)
        await app.coordinator.settled()

        #expect(app.server.count("GET /v1/library") == 2)
        #expect(app.coordinator.failure(of: .library) == nil)
        #expect(app.coordinator.blockedUntil == nil)
    }

    @Test func aBlockStopsTheOtherDatasetsToo() async throws {
        let app = try Harness()
        app.server["GET /v1/library"] = .status(429, retryAfter: "3600")
        app.server["GET /v1/me"] = .status(500)
        app.path.isOnline = false
        await app.launch()

        app.path.set(true)
        await app.coordinator.settled()
        let meRequests = app.server.count("GET /v1/me")
        await app.foreground()

        #expect(app.server.count("GET /v1/me") == meRequests)
        #expect(meRequests < 3)
        #expect(app.coordinator.failure(of: .account) == .updateFailed)
    }

    @Test func retriedLettersAreNotFetchedTwice() async throws {
        let app = try Harness()
        app.server["GET /v1/library"] = library(
            picked: [article(1, kind: "newsletter"), article(2, kind: "newsletter")])
        app.server[letterRoute(1)] = .ok(#"{"text":"One"}"#)
        app.server.replies[letterRoute(2)] = [.status(503), .ok(#"{"text":"Two"}"#)]

        await app.launch()

        #expect(app.server.count(letterRoute(1)) == 1)
        #expect(try app.all(Article.self).compactMap(\.letterText).sorted() == ["One", "Two"])
    }

    /// The Feed isn't stored, but is fetched once per process and retried like the rest.
    @Test func aRegisteredDatasetSyncsByTheSameRules() async throws {
        let app = try Harness()
        app.server.replies["GET /v1/feed"] = [.status(503), .ok(#"{"articles":[]}"#)]
        var feeds: [Int] = []
        await app.launch()

        let client = app.coordinator.client
        app.coordinator.register(.feed) {
            let count = try await client.feedFeed().ok.body.json.articles.count
            return { _ in feeds.append(count) }
        }
        await app.coordinator.settled()
        await app.foreground()

        #expect(feeds == [0])
        #expect(app.server.count("GET /v1/feed") == 2)
        #expect(app.coordinator.hasSynced(.feed))
    }

    @Test func aWriteThatCantReachTheServerStopsWritesUntilTheNextTrigger() async throws {
        let app = try Harness()
        await app.launch()
        app.server["GET /v1/rss-subscriptions"] = .status(503)

        _ = try? await app.coordinator.client.rssSubscriptionSubscriptions()

        #expect(app.coordinator.outage == .serverUnreachable)
        await app.foreground()
        #expect(app.coordinator.outage == nil)
    }

    @Test func aFeedThatCantBeReadIsNotTheServerBeingUnreachable() async throws {
        let app = try Harness()
        await app.launch()
        var reply = Reply(status: 502, json: #"{"detail":"RSS"}"#)
        reply.headers[.contentType] = "application/problem+json"
        app.server["POST /v1/rss-subscriptions/preview"] = reply

        let error = await #expect(throws: (any Error).self) {
            _ = try await app.coordinator.client.rssSubscriptionPreview(body: .json(.init(url: "u")))
        }

        #expect((error.map(cause) as? HTTPFailure)?.detail == "RSS")
        #expect(app.coordinator.outage == nil)
    }

    /// A write that succeeds while its dataset is being fetched isn't in the answer on the way.
    @Test func aLocalWriteDuringASyncOutlivesTheReplacement() async throws {
        let app = try Harness()
        let gate = Gate()
        app.server["GET /v1/library"] = library(picked: [article(1)])
        app.server.before = { route in
            if route == "GET /v1/library" { await gate.wait() }
        }
        app.coordinator.start()
        await gate.reached()

        try app.coordinator.update(.library) { context in
            context.insert(
                Article(
                    id: articleID(2), title: "Just picked", url: "https://a.test/2", sourceKind: .rss,
                    isDiscarded: false, decidedAt: app.clock.now))
        }
        #expect(try app.all(Article.self).map(\.title) == ["Just picked"])
        gate.open()
        await app.coordinator.settled()

        #expect(try app.all(Article.self).map(\.title).sorted() == ["Just picked", "Title"])
    }

    @Test func aStoppedCoordinatorWritesNothing() async throws {
        let app = try Harness()
        let gate = Gate()
        app.server.before = { _ in await gate.wait() }
        app.coordinator.start()
        await gate.reached()

        app.coordinator.stop()
        gate.open()
        await app.coordinator.settled()
        app.path.set(true)
        await app.foreground()

        #expect(try app.all(SyncRecord.self).isEmpty)
    }
}

/// Holds requests in flight until opened.
@MainActor
final class Gate {
    private var isOpen = false
    private var waiting: [CheckedContinuation<Void, Never>] = []
    private var watching: CheckedContinuation<Void, Never>?

    func wait() async {
        guard !isOpen else { return }
        await withCheckedContinuation {
            waiting.append($0)
            watching?.resume()
            watching = nil
        }
    }

    /// Returns once something is waiting.
    func reached() async {
        guard waiting.isEmpty else { return }
        await withCheckedContinuation { watching = $0 }
    }

    func open() {
        isOpen = true
        waiting.forEach { $0.resume() }
        waiting = []
    }
}
