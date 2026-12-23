import Foundation
import SwiftData
import Testing

@testable import Joobjoob

@MainActor
struct DeckTests {
    @Test func theFeedIsFetchedOnceAProcess() async throws {
        let app = try await DeckHarness()

        await app.foreground()

        #expect(app.ids == [1, 2, 3])
        #expect(app.server.count("GET /v1/feed") == 1)
    }

    @Test func aPickTakesTheArticleOutBeforeItsWriteIsAnswered() async throws {
        let app = try await DeckHarness()

        #expect(app.deck.decide(.pick, about: articleID(1)))

        #expect(app.ids == [2, 3])
        await app.deck.settled()
        #expect(app.states(of: 1) == ["PICKED"])
        #expect(app.ids == [2, 3])
    }

    @Test func onlyTheFirstArticleCanBeDecided() async throws {
        let app = try await DeckHarness()

        #expect(!app.deck.decide(.pick, about: articleID(2)))

        await app.deck.settled()
        #expect(app.ids == [1, 2, 3])
        #expect(!app.deck.canUndo)
        #expect(app.states(of: 2) == [])
    }

    @Test(arguments: [Reply.status(500), Reply.status(404)])
    func aRefusedWriteBringsTheArticleBackAndIsNotRetried(answer: Reply) async throws {
        let app = try await DeckHarness()
        app.server[stateRoute(1)] = answer

        app.deck.decide(.discard, about: articleID(1))
        await app.deck.settled()

        #expect(app.ids == [1, 2, 3])
        #expect(app.deck.saveFailures == 1)
        #expect(!app.deck.canUndo)
        #expect(app.states(of: 1) == ["DISCARDED"])
    }

    @Test func aLostConnectionBringsTheArticleBack() async throws {
        let app = try await DeckHarness()
        let writes = app.holdWrites()

        app.deck.decide(.pick, about: articleID(1))
        await writes.arrivals(1)
        writes.drop()
        await app.deck.settled()

        #expect(app.ids == [1, 2, 3])
        #expect(app.deck.saveFailures == 1)
    }

    @Test func ofThreeOverlappingWritesTheFailedOneBringsBackOnlyItsArticle() async throws {
        let app = try await DeckHarness()
        let writes = app.holdWrites()

        for number in 1...3 {
            app.deck.decide(.pick, about: articleID(number))
            await writes.arrivals(number)
        }
        writes.drop(1)
        // Handled before the others are answered, so that their answers end the outage it starts.
        while app.deck.saveFailures == 0 {
            await Task.yield()
        }
        writes.answer(1)
        writes.answer(0)
        await app.deck.settled()

        #expect(app.ids == [2])
        #expect(app.deck.saveFailures == 1)
        #expect(app.deck.canUndo)
    }

    @Test func undoPutsTheArticleBackAtOnceAndWritesItAfterThePickIsAnswered() async throws {
        let app = try await DeckHarness()
        let writes = app.holdWrites()

        app.deck.decide(.pick, about: articleID(1))
        #expect(app.deck.canUndo)
        #expect(app.deck.undo())

        #expect(app.ids == [1, 2, 3])
        #expect(!app.deck.canUndo)
        await writes.arrivals(1)
        #expect(writes.held == 1)
        writes.answer()
        await writes.arrivals(1)
        writes.answer()
        await app.deck.settled()
        #expect(app.states(of: 1) == ["PICKED", "RECEIVED"])
        #expect(app.deck.saveFailures == 0)
    }

    @Test func undoRunsInReverseAndRestoresTheOriginalOrder() async throws {
        let app = try await DeckHarness()
        app.deck.decide(.pick, about: articleID(1))
        app.deck.decide(.discard, about: articleID(2))

        app.deck.undo()
        #expect(app.ids == [2, 3])
        app.deck.undo()
        #expect(app.ids == [1, 2, 3])
        #expect(!app.deck.undo())
    }

    @Test func anUndoQueuedBehindAFailedPickIsNeverSent() async throws {
        let app = try await DeckHarness()
        let writes = app.holdWrites()

        app.deck.decide(.pick, about: articleID(1))
        app.deck.undo()
        await writes.arrivals(1)
        writes.drop()
        await app.deck.settled()

        #expect(app.states(of: 1) == ["PICKED"])
        #expect(app.ids == [1, 2, 3])
        #expect(!app.deck.canUndo)
        #expect(app.deck.saveFailures == 1)
    }

    @Test func aFailedWriteLeavesALaterDecisionAboutTheSameArticle() async throws {
        let app = try await DeckHarness()
        let writes = app.holdWrites()

        app.deck.decide(.pick, about: articleID(1))
        app.deck.undo()
        app.deck.decide(.discard, about: articleID(1))
        await writes.arrivals(1)
        writes.drop()
        await writes.arrivals(1)
        writes.answer()
        await app.deck.settled()

        // The Undo was dropped with its Pick; the Discard after it still goes.
        #expect(app.states(of: 1) == ["PICKED", "DISCARDED"])
        #expect(app.ids == [2, 3])
        #expect(app.deck.canUndo)
    }

    @Test func aDiscardWaitingOnAnUndoThatFailsIsTakenBackToThePickTheServerHolds() async throws {
        let app = try await DeckHarness()
        app.deck.decide(.pick, about: articleID(1))
        await app.deck.settled()
        let writes = app.holdWrites()

        app.deck.undo()
        app.deck.decide(.discard, about: articleID(1))
        await writes.arrivals(1)
        writes.drop()
        await app.deck.settled()

        // The server still holds the Pick, and so do the screen and the 보관함. The user is told.
        #expect(app.states(of: 1) == ["PICKED", "RECEIVED"])
        #expect(app.ids == [2, 3])
        #expect(try app.library().map(\.isDiscarded) == [false])
        #expect(app.deck.saveFailures == 1)

        // What can be undone is that Pick, once the outage the lost connection started is over.
        app.server.before = { _ in }
        await app.foreground()
        app.server[stateRoute(1)] = stored(1, "RECEIVED")
        app.deck.undo()
        await app.deck.settled()
        #expect(app.states(of: 1) == ["PICKED", "RECEIVED", "RECEIVED"])
        #expect(app.ids == [1, 2, 3])
        #expect(!app.deck.canUndo)
    }

    @Test func anUndoAfterThatDiscardStillGoesThrough() async throws {
        let app = try await DeckHarness()
        app.deck.decide(.pick, about: articleID(1))
        await app.deck.settled()
        app.server.replies[stateRoute(1)] = [stored(1, "RECEIVED")]
        let writes = app.holdWrites()

        app.deck.undo()
        app.deck.decide(.discard, about: articleID(1))
        app.deck.undo()
        await writes.arrivals(1)
        writes.drop()
        await writes.arrivals(1)
        writes.answer()
        await app.deck.settled()

        #expect(app.states(of: 1) == ["PICKED", "RECEIVED", "RECEIVED"])
        #expect(app.ids == [1, 2, 3])
        #expect(try app.library().isEmpty)
        #expect(!app.deck.canUndo)
    }

    @Test func aFailedUndoTakesTheArticleOutAgainAndCanBeRunAgain() async throws {
        let app = try await DeckHarness()
        app.server.replies[stateRoute(1)] = [stored(1, "PICKED"), .status(500), stored(1, "RECEIVED")]
        app.deck.decide(.pick, about: articleID(1))
        await app.deck.settled()

        app.deck.undo()
        #expect(app.ids == [1, 2, 3])
        await app.deck.settled()

        #expect(app.ids == [2, 3])
        #expect(app.deck.canUndo)
        #expect(app.deck.saveFailures == 1)

        app.deck.undo()
        await app.deck.settled()
        #expect(app.ids == [1, 2, 3])
        #expect(!app.deck.canUndo)
    }

    @Test func aWrittenPickAndDiscardAreAddedToTheLibraryWithoutARefetch() async throws {
        let app = try await DeckHarness()
        app.server[stateRoute(2)] = stored(2, "DISCARDED", at: "2026-12-21T09:00:00Z")

        app.deck.decide(.pick, about: articleID(1))
        app.deck.decide(.discard, about: articleID(2))
        await app.deck.settled()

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
        let app = try await DeckHarness()
        app.server.replies[stateRoute(1)] = [stored(1, "PICKED"), stored(1, "RECEIVED")]

        app.deck.decide(.pick, about: articleID(1))
        app.deck.undo()
        await app.deck.settled()

        #expect(try app.library().isEmpty)
    }

    @Test func aFailedWriteLeavesTheLibraryAsItWas() async throws {
        let app = try await DeckHarness()
        app.server.replies[stateRoute(1)] = [stored(1, "PICKED"), .status(500)]
        app.server[stateRoute(2)] = .status(500)

        app.deck.decide(.pick, about: articleID(1))
        app.deck.decide(.pick, about: articleID(2))
        await app.deck.settled()
        app.deck.undo()
        await app.deck.settled()

        #expect(try app.library().map(\.id) == [articleID(1)])
    }

    /// The Library's own sync was still under way, and its answer from before the Pick.
    @Test func aPickSurvivesALibrarySyncThatWasUnderWay() async throws {
        let gate = WriteGate()
        let app = try await DeckHarness { server in
            server.before = { route in
                if route == "GET /v1/library" { try await gate.hold() }
            }
        } launched: { app in
            await gate.arrivals(1)
            // The Feed is fetched beside the held Library.
            while app.coordinator.isSyncing(.deck) {
                await Task.yield()
            }
        }

        app.deck.decide(.pick, about: articleID(1))
        await app.deck.settled()
        gate.answer()
        await app.app.coordinator.settled()

        #expect(try app.library().map(\.id) == [articleID(1)])
    }

    @Test func aPickedNewsletterArticleGetsItsLetter() async throws {
        let app = try await DeckHarness([feedArticle(1, kind: "newsletter"), feedArticle(2)])
        app.server[letterRoute(1)] = .ok(#"{"html":"<p>Hello</p>","text":"Hello"}"#)

        app.deck.decide(.pick, about: articleID(1))
        app.deck.decide(.pick, about: articleID(2))
        await app.deck.settled()

        #expect(try app.library().map(\.letterHTML) == ["<p>Hello</p>", nil])
        #expect(try app.library().map(\.letterText) == ["Hello", nil])
        #expect(app.server.count(letterRoute(2)) == 0)
    }

    @Test func aDiscardedNewsletterArticleGetsItsLetter() async throws {
        let app = try await DeckHarness([feedArticle(1, kind: "newsletter")])
        app.server[stateRoute(1)] = stored(1, "DISCARDED")
        app.server[letterRoute(1)] = .ok(#"{"html":"<p>Hello</p>","text":"Hello"}"#)

        app.deck.decide(.discard, about: articleID(1))
        await app.deck.settled()

        #expect(try app.library().map(\.letterHTML) == ["<p>Hello</p>"])
        #expect(try app.library().map(\.letterText) == ["Hello"])
    }

    @Test(arguments: [Reply.status(404), Reply.status(500)])
    func aLetterThatCannotBeFetchedKeepsThePick(answer: Reply) async throws {
        let app = try await DeckHarness([feedArticle(1, kind: "newsletter")])
        app.server[letterRoute(1)] = answer

        app.deck.decide(.pick, about: articleID(1))
        await app.deck.settled()

        #expect(try app.library().map(\.letterText) == [nil])
        #expect(app.ids == [])
        #expect(app.deck.saveFailures == 0)
    }

    @Test func nothingIsDecidedOrUndoneWhileOffline() async throws {
        let app = try await DeckHarness()
        app.deck.decide(.pick, about: articleID(1))
        await app.deck.settled()

        app.app.path.set(false)

        #expect(!app.deck.canDecide)
        #expect(!app.deck.canUndo)
        #expect(!app.deck.decide(.pick, about: articleID(2)))
        #expect(!app.deck.undo())
        #expect(app.ids == [2, 3])

        app.app.path.set(true)
        #expect(app.deck.canDecide)
        #expect(app.deck.canUndo)
    }

    @Test func swipingStopsWhenAWriteFindsTheServerUnreachable() async throws {
        let app = try await DeckHarness()
        app.server[stateRoute(1)] = .status(503)

        app.deck.decide(.pick, about: articleID(1))
        await app.deck.settled()

        #expect(!app.deck.canDecide)
        await app.foreground()
        #expect(app.deck.canDecide)
    }

    @Test func anArticleOfAnEndedRSSSubscriptionIsHidden() async throws {
        let subscription = articleID(8)
        let app = try await DeckHarness([feedArticle(1, feedID: subscription), feedArticle(2)]) { server in
            server["GET /v1/rss-subscriptions"] = .ok("""
                {"subscriptions":[{"id":"\(subscription.uuidString)","url":"https://f.test/rss","title":"Feed"}]}
                """)
        }
        app.deck.decide(.pick, about: articleID(1))
        app.deck.undo()
        await app.deck.settled()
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
        let app = try await DeckHarness([feedArticle(1, feedID: articleID(8))]) { server in
            server["GET /v1/subscriptions"] = .status(500)
        }

        #expect(app.ids == [1])
    }

    @Test func aWriteAnsweredAfterSyncingStoppedIsNotStored() async throws {
        let app = try await DeckHarness()
        let writes = app.holdWrites()
        app.deck.decide(.pick, about: articleID(1))
        await writes.arrivals(1)

        app.app.coordinator.stop()
        writes.answer()
        await app.deck.settled()

        #expect(try app.library().isEmpty)
    }
}

private func date(_ text: String) -> Date {
    try! Date(text, strategy: .iso8601)
}
