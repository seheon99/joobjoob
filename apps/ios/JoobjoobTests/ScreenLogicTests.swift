import Foundation
import Testing

@testable import Joobjoob

@MainActor
struct DatasetStatusTests {
    @Test func loadsUntilTheFirstAnswer() throws {
        let harness = try Harness()

        #expect(harness.coordinator.status(of: .library, hasSnapshot: false) == .loading)
        #expect(harness.coordinator.status(of: .library, hasSnapshot: true) == .ready(nil))
    }

    @Test func showsTheFailureInPlaceOfAMissingSnapshotAndAboveAStoredOne() async throws {
        let harness = try Harness()
        harness.server["GET /v1/library"] = .status(503)
        await harness.launch()

        #expect(harness.coordinator.status(of: .library, hasSnapshot: false) == .failed(.serverUnreachable))
        #expect(harness.coordinator.status(of: .library, hasSnapshot: true) == .ready(.serverUnreachable))
    }

    @Test func showsAnOutageOverADatasetThatAlreadySynced() async throws {
        let harness = try Harness()
        await harness.launch()
        harness.path.set(false)

        #expect(harness.coordinator.status(of: .library, hasSnapshot: true) == .ready(.offline))
    }

    @Test func onlyAFailedUpdateOffersARetry() {
        #expect(SyncFailure.updateFailed.offersRetry)
        #expect(!SyncFailure.offline.offersRetry)
        #expect(!SyncFailure.serverUnreachable.offersRetry)
    }
}

struct LibraryDayTests {
    private let calendar: Calendar = {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "Asia/Seoul")!
        return calendar
    }()

    private func date(_ text: String) -> Date { try! Date(text, strategy: .iso8601) }

    @Test func groupsByLocalDayNamingTodayYesterdayAndTheDate() {
        let now = date("2026-12-23T12:00:00Z")
        let dates = [
            "2026-12-22T15:30:00Z",  // 12월 23일 in Seoul
            "2026-12-22T14:00:00Z", "2026-12-01T03:00:00Z", "2025-12-31T03:00:00Z",
        ].map(date)

        let days = libraryDays(dates, decidedAt: \.self, now: now, calendar: calendar)

        #expect(days.map(\.label) == ["오늘", "어제", "12월 1일 화요일", "2025년 12월 31일 수요일"])
        #expect(days.map(\.items.count) == [1, 1, 1, 1])
    }

    @Test func putsTheLatestDecisionFirst() {
        let dates = ["2026-12-23T01:00:00Z", "2026-12-23T02:00:00Z"].map(date)

        let days = libraryDays(dates, decidedAt: \.self, now: date("2026-12-23T12:00:00Z"), calendar: calendar)

        #expect(days.map(\.items) == [dates.reversed()])
    }
}

struct DeckLogicTests {
    @Test(arguments: [
        (80.0, 0.0, Decision.pick), (-80, 10, .discard), (79, 0, nil), (90, 100, nil), (0, -200, nil),
    ] as [(Double, Double, Decision?)])
    func swipesDecideOnlyHorizontally(x: Double, y: Double, decision: Decision?) {
        #expect(swipeDecision(CGSize(width: x, height: y)) == decision)
    }

    @Test func anEmptyFeedIsCaughtUpOnlyWithARssSubscription() {
        #expect(EmptyDeck(rssSubscriptions: 1, hasSubscriptionSnapshot: true) == .caughtUp)
        #expect(EmptyDeck(rssSubscriptions: 0, hasSubscriptionSnapshot: true) == .noSubscription)
        #expect(EmptyDeck(rssSubscriptions: 0, hasSubscriptionSnapshot: false) == .unknown)
    }
}

struct LetterDocumentTests {
    @Test func forbidsScriptsAndFrames() {
        let document = letterDocument("<p>hi</p>")

        #expect(document.contains("default-src 'none'"))
        #expect(!document.contains("script-src"))
        #expect(document.hasSuffix("<p>hi</p>"))
    }

    @Test func loadsOnlyTheDocumentItWasGiven() {
        let blank = URL(string: "about:blank")!
        let web = URL(string: "https://a.test")!

        #expect(letterNavigation(to: blank, isLinkTap: false) == .load)
        // A meta refresh or a redirect.
        #expect(letterNavigation(to: web, isLinkTap: false) == .block)
        #expect(letterNavigation(to: web, isLinkTap: true) == .openOutside(web))
        #expect(letterNavigation(to: URL(string: "tel:123")!, isLinkTap: true) == .block)
    }

    @Test func opensOnlyWebAddresses() {
        #expect(webURL("https://a.test/x") != nil)
        #expect(webURL("javascript:alert(1)") == nil)
        #expect(webURL("file:///etc/hosts") == nil)
    }
}

@MainActor
struct SubscriptionImageTests {
    private let feeds = [
        CatalogFeed(url: "https://a.test/rss", title: "A", imageURL: "https://api.test/a.png", position: 0),
        CatalogFeed(url: "https://b.test/rss", title: "B", position: 1),
    ]
    private let newsletters = [
        CatalogNewsletter(
            id: "a", name: "A", summary: "", signupPageURL: "https://a.test", imageURL: "https://api.test/a.png",
            position: 0),
        CatalogNewsletter(id: "b", name: "B", summary: "", signupPageURL: "https://b.test", position: 1),
    ]

    @Test(arguments: [
        ("https://a.test/rss", "https://api.test/a.png"),
        ("https://b.test/rss", nil),
        // Added by its address, though the Catalog has another feed of the same host.
        ("https://a.test/other", nil),
    ])
    func aFeedHasTheImageOfItsCatalogFeed(url: String, image: String?) {
        #expect(feeds.imageURL(ofFeed: url) == image)
    }

    @Test(arguments: [("a", "https://api.test/a.png"), ("b", nil), ("gone", nil), (nil, nil)])
    func aNewsletterHasTheImageOfItsCatalogNewsletter(id: String?, image: String?) {
        #expect(newsletters.imageURL(ofNewsletter: id) == image)
    }
}

struct AddressHandleTests {
    @Test func keepsOnlyWhatAHandleMayHold() {
        #expect(addressHandle("Se-Heon 9!한") == "seheon9")
        #expect(addressHandle(String(repeating: "a", count: 30)).count == 20)
    }
}
