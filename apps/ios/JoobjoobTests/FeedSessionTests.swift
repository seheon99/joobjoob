import Foundation
import SwiftData
import Testing

@testable import Joobjoob

@MainActor
struct FeedSessionTests {
    @Test func theFeedIsFetchedOnceAProcess() async throws {
        let app = try await FeedHarness()

        await app.foreground()

        #expect(app.ids == [1, 2, 3])
        #expect(app.server.count("GET /v1/feed") == 1)
    }

    @Test func aPickTakesTheArticleOutBeforeItsWriteIsAnswered() async throws {
        let app = try await FeedHarness()

        #expect(app.session.decide(.pick, about: articleID(1)))

        #expect(app.ids == [2, 3])
        await app.session.settled()
        #expect(app.states(of: 1) == ["PICKED"])
        #expect(app.ids == [2, 3])
    }

    @Test func onlyTheFirstArticleCanBeDecided() async throws {
        let app = try await FeedHarness()

        #expect(!app.session.decide(.pick, about: articleID(2)))

        await app.session.settled()
        #expect(app.ids == [1, 2, 3])
        #expect(!app.session.canUndo)
        #expect(app.states(of: 2) == [])
    }

    @Test(arguments: [Reply.status(500), Reply.status(404)])
    func aRefusedWriteBringsTheArticleBackAndIsNotRetried(answer: Reply) async throws {
        let app = try await FeedHarness()
        app.server[stateRoute(1)] = answer

        app.session.decide(.discard, about: articleID(1))
        await app.session.settled()

        #expect(app.ids == [1, 2, 3])
        #expect(app.session.saveFailures == 1)
        #expect(!app.session.canUndo)
        #expect(app.states(of: 1) == ["DISCARDED"])
    }

    @Test func aLostConnectionBringsTheArticleBack() async throws {
        let app = try await FeedHarness()
        let writes = app.holdWrites()

        app.session.decide(.pick, about: articleID(1))
        await writes.arrivals(1)
        writes.drop()
        await app.session.settled()

        #expect(app.ids == [1, 2, 3])
        #expect(app.session.saveFailures == 1)
    }

    @Test func ofThreeOverlappingWritesTheFailedOneBringsBackOnlyItsArticle() async throws {
        let app = try await FeedHarness()
        let writes = app.holdWrites()

        for number in 1...3 {
            app.session.decide(.pick, about: articleID(number))
            await writes.arrivals(number)
        }
        writes.drop(1)
        // Handled before the others are answered, so that their answers end the outage it starts.
        while app.session.saveFailures == 0 {
            await Task.yield()
        }
        writes.answer(1)
        writes.answer(0)
        await app.session.settled()

        #expect(app.ids == [2])
        #expect(app.session.saveFailures == 1)
        #expect(app.session.canUndo)
    }

    @Test func undoPutsTheArticleBackAtOnceAndWritesItAfterThePickIsAnswered() async throws {
        let app = try await FeedHarness()
        let writes = app.holdWrites()

        app.session.decide(.pick, about: articleID(1))
        #expect(app.session.canUndo)
        #expect(app.session.undo())

        #expect(app.ids == [1, 2, 3])
        #expect(!app.session.canUndo)
        await writes.arrivals(1)
        #expect(writes.held == 1)
        writes.answer()
        await writes.arrivals(1)
        writes.answer()
        await app.session.settled()
        #expect(app.states(of: 1) == ["PICKED", "RECEIVED"])
        #expect(app.session.saveFailures == 0)
    }

    @Test func undoRunsInReverseAndRestoresTheOriginalOrder() async throws {
        let app = try await FeedHarness()
        app.session.decide(.pick, about: articleID(1))
        app.session.decide(.discard, about: articleID(2))

        app.session.undo()
        #expect(app.ids == [2, 3])
        app.session.undo()
        #expect(app.ids == [1, 2, 3])
        #expect(!app.session.undo())
    }

    @Test func anUndoQueuedBehindAFailedPickIsNeverSent() async throws {
        let app = try await FeedHarness()
        let writes = app.holdWrites()

        app.session.decide(.pick, about: articleID(1))
        app.session.undo()
        await writes.arrivals(1)
        writes.drop()
        await app.session.settled()

        #expect(app.states(of: 1) == ["PICKED"])
        #expect(app.ids == [1, 2, 3])
        #expect(!app.session.canUndo)
        #expect(app.session.saveFailures == 1)
    }

    @Test func aFailedWriteLeavesALaterDecisionAboutTheSameArticle() async throws {
        let app = try await FeedHarness()
        let writes = app.holdWrites()

        app.session.decide(.pick, about: articleID(1))
        app.session.undo()
        app.session.decide(.discard, about: articleID(1))
        await writes.arrivals(1)
        writes.drop()
        await writes.arrivals(1)
        writes.answer()
        await app.session.settled()

        // The Undo was dropped with its Pick; the Discard after it still goes.
        #expect(app.states(of: 1) == ["PICKED", "DISCARDED"])
        #expect(app.ids == [2, 3])
        #expect(app.session.canUndo)
    }

    @Test func aDiscardWaitingOnAnUndoThatFailsIsTakenBackToThePickTheServerHolds() async throws {
        let app = try await FeedHarness()
        app.session.decide(.pick, about: articleID(1))
        await app.session.settled()
        let writes = app.holdWrites()

        app.session.undo()
        app.session.decide(.discard, about: articleID(1))
        await writes.arrivals(1)
        writes.drop()
        await app.session.settled()

        // The server still holds the Pick, and so do the screen and the 보관함. The user is told.
        #expect(app.states(of: 1) == ["PICKED", "RECEIVED"])
        #expect(app.ids == [2, 3])
        #expect(try app.library().map(\.isDiscarded) == [false])
        #expect(app.session.saveFailures == 1)

        // What can be undone is that Pick, once the outage the lost connection started is over.
        app.server.before = { _ in }
        await app.foreground()
        app.server[stateRoute(1)] = stored(1, "RECEIVED")
        app.session.undo()
        await app.session.settled()
        #expect(app.states(of: 1) == ["PICKED", "RECEIVED", "RECEIVED"])
        #expect(app.ids == [1, 2, 3])
        #expect(!app.session.canUndo)
    }

    @Test func anUndoAfterThatDiscardStillGoesThrough() async throws {
        let app = try await FeedHarness()
        app.session.decide(.pick, about: articleID(1))
        await app.session.settled()
        app.server.replies[stateRoute(1)] = [stored(1, "RECEIVED")]
        let writes = app.holdWrites()

        app.session.undo()
        app.session.decide(.discard, about: articleID(1))
        app.session.undo()
        await writes.arrivals(1)
        writes.drop()
        await writes.arrivals(1)
        writes.answer()
        await app.session.settled()

        #expect(app.states(of: 1) == ["PICKED", "RECEIVED", "RECEIVED"])
        #expect(app.ids == [1, 2, 3])
        #expect(try app.library().isEmpty)
        #expect(!app.session.canUndo)
    }

    @Test func aFailedUndoTakesTheArticleOutAgainAndCanBeRunAgain() async throws {
        let app = try await FeedHarness()
        app.server.replies[stateRoute(1)] = [stored(1, "PICKED"), .status(500), stored(1, "RECEIVED")]
        app.session.decide(.pick, about: articleID(1))
        await app.session.settled()

        app.session.undo()
        #expect(app.ids == [1, 2, 3])
        await app.session.settled()

        #expect(app.ids == [2, 3])
        #expect(app.session.canUndo)
        #expect(app.session.saveFailures == 1)

        app.session.undo()
        await app.session.settled()
        #expect(app.ids == [1, 2, 3])
        #expect(!app.session.canUndo)
    }

    @Test func aWrittenPickAndDiscardAreAddedToTheLibraryWithoutARefetch() async throws {
        let app = try await FeedHarness()
        app.server[stateRoute(2)] = stored(2, "DISCARDED", at: "2026-12-21T09:00:00Z")

        app.session.decide(.pick, about: articleID(1))
        app.session.decide(.discard, about: articleID(2))
        await app.session.settled()

        let library = try app.library()
        #expect(library.map(\.id) == [articleID(1), articleID(2)])
        #expect(library.map(\.title) == ["Article 1", "Article 2"])
        #expect(library.map(\.isDiscarded) == [false, true])
        #expect(library.map(\.isRead) == [false, false])
        // The server's time of the change, which the Library groups by.
        #expect(library.map(\.decidedAt) == [date("2026-12-20T09:00:00Z"), date("2026-12-21T09:00:00Z")])
        #expect(app.server.count("GET /v1/library") == 1)
    }

    @Test func aWrittenUndoTakesTheArticleOutOfTheLibrary() async throws {
        let app = try await FeedHarness()
        app.server.replies[stateRoute(1)] = [stored(1, "PICKED"), stored(1, "RECEIVED")]

        app.session.decide(.pick, about: articleID(1))
        app.session.undo()
        await app.session.settled()

        #expect(try app.library().isEmpty)
    }

    @Test func aFailedWriteLeavesTheLibraryAsItWas() async throws {
        let app = try await FeedHarness()
        app.server.replies[stateRoute(1)] = [stored(1, "PICKED"), .status(500)]
        app.server[stateRoute(2)] = .status(500)

        app.session.decide(.pick, about: articleID(1))
        app.session.decide(.pick, about: articleID(2))
        await app.session.settled()
        app.session.undo()
        await app.session.settled()

        #expect(try app.library().map(\.id) == [articleID(1)])
    }

    @Test func aLibraryRefreshPreservesADiscardMadeWhileItsSnapshotWasLoading() async throws {
        let app = try await LibraryHarness([libraryArticle(1)])
        let request = AsyncLatch()
        app.server.before = { route in
            if route == "GET /v1/library" { await request.wait() }
        }
        let refresh = Task { await app.session.refresh() }
        await request.entered()

        #expect(app.session.discard(articleID(1)))
        await app.session.settled()
        await request.release()
        await refresh.value

        #expect(try app.pickedIDs() == [])
        #expect(try app.discardedIDs() == [articleID(1)])
    }

    @Test func libraryDiscardRemovesThePickedRowAndUndoRestoresItWithoutReturningItToTheFeed() async throws {
        let app = try await LibraryHarness([libraryArticle(1)])

        #expect(app.session.discard(articleID(1)))
        #expect(app.session.acceptedDiscards == 1)
        #expect(try app.pickedIDs() == [])
        await app.session.settled()
        #expect(app.states(of: 1) == ["DISCARDED"])
        #expect(app.session.undo())
        #expect(try app.pickedIDs() == [articleID(1)])
        await app.session.settled()
        #expect(app.states(of: 1) == ["DISCARDED", "PICKED"])
        #expect(!app.session.canUndo)
        #expect(app.session.acceptedDiscards == 1)
    }

    @Test func libraryUndoAppliesOnlyToTheLatestSuccessfulDiscard() async throws {
        let app = try await LibraryHarness([libraryArticle(1), libraryArticle(2)])

        #expect(app.session.discard(articleID(1)))
        await app.session.settled()
        #expect(app.session.discard(articleID(2)))
        await app.session.settled()
        #expect(app.session.undo())
        await app.session.settled()
        #expect(app.states(of: 1) == ["DISCARDED"])
        #expect(app.states(of: 2) == ["DISCARDED", "PICKED"])
        #expect(try app.pickedIDs() == [articleID(2)])
    }

    @Test func aFailedLibraryDiscardRestoresItsRowAndDoesNotCreateAnUndo() async throws {
        let app = try await LibraryHarness([libraryArticle(1)])
        app.server[stateRoute(1)] = .status(500)

        #expect(app.session.discard(articleID(1)))
        #expect(try app.pickedIDs() == [])
        await app.session.settled()
        #expect(try app.pickedIDs() == [articleID(1)])
        #expect(!app.session.canUndo)
        #expect(app.session.saveFailures == 1)
    }

    @Test func aFailedLibraryUndoRestoresTheDiscardedRowAndReportsTheFailure() async throws {
        let app = try await LibraryHarness([libraryArticle(1)])
        #expect(app.session.discard(articleID(1)))
        await app.session.settled()
        app.server[stateRoute(1)] = .status(500)

        #expect(app.session.undo())
        #expect(try app.pickedIDs() == [articleID(1)])
        await app.session.settled()

        #expect(try app.pickedIDs() == [])
        #expect(try app.discardedIDs() == [articleID(1)])
        #expect(app.session.saveFailures == 1)
    }

    @Test func aFailedLaterDiscardKeepsThePreviousSuccessfulDiscardUndoable() async throws {
        let app = try await LibraryHarness([libraryArticle(1), libraryArticle(2)])
        #expect(app.session.discard(articleID(1)))
        await app.session.settled()
        app.server[stateRoute(2)] = .status(500)
        #expect(app.session.discard(articleID(2)))
        await app.session.settled()

        #expect(app.session.canUndo)
        #expect(app.session.undo())
        await app.session.settled()
        #expect(app.states(of: 1) == ["DISCARDED", "PICKED"])
    }

    @Test func openingTheLibraryAgainLoadsCurrentServerDecisions() async throws {
        let app = try await LibraryHarness([libraryArticle(1)])
        app.server["GET /v1/library"] = library(picked: [article(1)])
        await app.session.refresh()
        await app.session.settled()
        app.server["GET /v1/library"] = library(discarded: [article(1)])
        await app.session.refresh()
        await app.session.settled()
        #expect(try app.pickedIDs() == [])
        #expect(try app.discardedIDs() == [articleID(1)])
    }

    @Test func anArticleReturnedByTheFeedContractAsDiscardedIsNotOfferedAgain() async throws {
        let app = try await FeedHarness([feedArticle(2), feedArticle(3)]) { server in
            server["GET /v1/library"] = library(discarded: [article(1)])
        }

        #expect(app.ids == [2, 3])
    }

    /// The Library's own sync was still under way, and its answer from before the Pick.
    @Test func aPickSurvivesALibrarySyncThatWasUnderWay() async throws {
        let gate = WriteGate()
        let app = try await FeedHarness { server in
            server.before = { route in
                if route == "GET /v1/library" { try await gate.hold() }
            }
        } launched: { app in
            await gate.arrivals(1)
            // The Feed is fetched beside the held Library.
            while app.coordinator.isSyncing(.feed) {
                await Task.yield()
            }
        }

        app.session.decide(.pick, about: articleID(1))
        await app.session.settled()
        gate.answer()
        await app.app.coordinator.settled()

        #expect(try app.library().map(\.id) == [articleID(1)])
    }

    @Test func aPickedNewsletterArticleGetsItsLetter() async throws {
        let app = try await FeedHarness([feedArticle(1, kind: "newsletter"), feedArticle(2)])
        app.server[letterRoute(1)] = .ok(#"{"html":"<p>Hello</p>","text":"Hello"}"#)

        app.session.decide(.pick, about: articleID(1))
        app.session.decide(.pick, about: articleID(2))
        await app.session.settled()

        #expect(try app.library().map(\.letterHTML) == ["<p>Hello</p>", nil])
        #expect(try app.library().map(\.letterText) == ["Hello", nil])
        #expect(app.server.count(letterRoute(2)) == 0)
    }

    @Test func aDiscardedNewsletterArticleGetsItsLetter() async throws {
        let app = try await FeedHarness([feedArticle(1, kind: "newsletter")])
        app.server[stateRoute(1)] = stored(1, "DISCARDED")
        app.server[letterRoute(1)] = .ok(#"{"html":"<p>Hello</p>","text":"Hello"}"#)

        app.session.decide(.discard, about: articleID(1))
        await app.session.settled()

        #expect(try app.library().map(\.letterHTML) == ["<p>Hello</p>"])
        #expect(try app.library().map(\.letterText) == ["Hello"])
    }

    @Test(arguments: [Reply.status(404), Reply.status(500)])
    func aLetterThatCannotBeFetchedKeepsThePick(answer: Reply) async throws {
        let app = try await FeedHarness([feedArticle(1, kind: "newsletter")])
        app.server[letterRoute(1)] = answer

        app.session.decide(.pick, about: articleID(1))
        await app.session.settled()

        #expect(try app.library().map(\.letterText) == [nil])
        #expect(app.ids == [])
        #expect(app.session.saveFailures == 0)
    }

    @Test func nothingIsDecidedOrUndoneWhileOffline() async throws {
        let app = try await FeedHarness()
        app.session.decide(.pick, about: articleID(1))
        await app.session.settled()

        app.app.path.set(false)

        #expect(!app.session.canDecide)
        #expect(!app.session.canUndo)
        #expect(!app.session.decide(.pick, about: articleID(2)))
        #expect(!app.session.undo())
        #expect(app.ids == [2, 3])

        app.app.path.set(true)
        #expect(app.session.canDecide)
        #expect(app.session.canUndo)
    }

    @Test func swipingStopsWhenAWriteFindsTheServerUnreachable() async throws {
        let app = try await FeedHarness()
        app.server[stateRoute(1)] = .status(503)

        app.session.decide(.pick, about: articleID(1))
        await app.session.settled()

        #expect(!app.session.canDecide)
        await app.foreground()
        #expect(app.session.canDecide)
    }

    @Test func anArticleOfAnEndedRSSSubscriptionIsHidden() async throws {
        let subscription = articleID(8)
        let app = try await FeedHarness([feedArticle(1, feedID: subscription), feedArticle(2)]) { server in
            server["GET /v1/rss-subscriptions"] = .ok("""
                {"subscriptions":[{"id":"\(subscription.uuidString)","url":"https://f.test/rss","title":"Feed"}]}
                """)
        }
        app.session.decide(.pick, about: articleID(1))
        app.session.undo()
        await app.session.settled()
        #expect(app.ids == [1, 2])

        // What an unsubscribe the server accepted writes.
        try app.app.coordinator.update(.subscriptions) { context in
            for old in try context.fetch(FetchDescriptor<RssSubscription>()) {
                context.delete(old)
            }
        }

        #expect(app.ids == [2])
    }

    @Test func nothingIsHiddenBeforeTheSubscriptionsHaveSynced() async throws {
        let app = try await FeedHarness([feedArticle(1, feedID: articleID(8))]) { server in
            server["GET /v1/subscriptions"] = .status(500)
        }

        #expect(app.ids == [1])
    }

    @Test func aWriteAnsweredAfterSyncingStoppedIsNotStored() async throws {
        let app = try await FeedHarness()
        let writes = app.holdWrites()
        app.session.decide(.pick, about: articleID(1))
        await writes.arrivals(1)

        app.app.coordinator.stop()
        writes.answer()
        await app.session.settled()

        #expect(try app.library().isEmpty)
    }
}

private actor AsyncLatch {
    private var released = false
    private var hasEntered = false
    private var waiters: [CheckedContinuation<Void, Never>] = []
    private var arrival: CheckedContinuation<Void, Never>?

    func wait() async {
        hasEntered = true
        arrival?.resume()
        arrival = nil
        guard !released else { return }
        await withCheckedContinuation { waiters.append($0) }
    }

    func entered() async {
        guard !hasEntered else { return }
        await withCheckedContinuation { arrival = $0 }
    }

    func release() {
        released = true
        waiters.forEach { $0.resume() }
        waiters = []
        arrival?.resume()
        arrival = nil
    }
}

private func date(_ text: String) -> Date {
    try! Date(text, strategy: .iso8601)
}

@MainActor
private struct LibraryHarness {
    let app: Harness
    let session: LibrarySession
    var server: FakeServer { app.server }

    init(_ items: [String]) async throws {
        app = try Harness()
        app.server["GET /v1/library"] = library(picked: items)
        for number in 1...3 { app.server[stateRoute(number)] = stored(number, "PICKED") }
        session = LibrarySession(sync: app.coordinator)
        app.coordinator.start()
        await app.coordinator.settled()
    }

    func states(of number: Int) -> [String] {
        (server.bodies[stateRoute(number)] ?? []).map { body in
            ["PICKED", "DISCARDED"].first { body.contains($0) } ?? body
        }
    }

    func pickedIDs() throws -> [UUID] {
        try app.all(Article.self).filter { !$0.isDiscarded }.map(\.id).sorted { $0.uuidString < $1.uuidString }
    }

    func discardedIDs() throws -> [UUID] {
        try app.all(Article.self).filter(\.isDiscarded).map(\.id)
    }
}

private func libraryArticle(_ number: Int) -> String {
    article(number, title: "Article \(number)")
}
