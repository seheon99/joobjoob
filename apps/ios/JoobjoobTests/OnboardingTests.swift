import Foundation
import SwiftData
import Testing

@testable import Joobjoob

private let feed = Onboarding.Source(kind: .rss, id: "https://a.test/rss", name: "A")
private let otherFeed = Onboarding.Source(kind: .rss, id: "https://b.test/rss", name: "B")
private let newsletter = Onboarding.Source(kind: .newsletter, id: "n", name: "N")

private let subscribeFeed = "POST /v1/rss-subscriptions"
private let subscribeNewsletter = "POST /v1/newsletter-subscriptions"
private let subscribedFeed = Reply(
    status: 201, json: #"{"id":"\#(articleID(1).uuidString)","url":"https://a.test/rss","title":"A"}"#)
private let subscribedNewsletter = Reply.ok(
    #"{"id":"n","name":"N","description":"d","signupUrl":"https://n.test","state":"CONFIRMING"}"#)

@MainActor
struct OnboardingLaunchTests {
    @Test func theFirstLaunchOnboards() async {
        let app = SessionHarness()

        await app.session.start()

        #expect(app.session.onboarding != nil)
    }

    @Test func onceFinishedItNeverShowsAgain() async {
        let first = SessionHarness()
        await first.session.start()

        first.session.finishOnboarding()

        #expect(first.session.onboarding == nil)
        // Signed out meanwhile, so this launch makes a new guest too.
        let next = SessionHarness(defaults: first.defaults)
        await next.session.start()
        #expect(next.user != nil)
        #expect(next.session.onboarding == nil)
    }

    @Test func leavingTheAppBeforeFinishingBringsItBack() async {
        let first = SessionHarness()
        await first.session.start()

        let next = SessionHarness(signedIn: first.credentials.credential, defaults: first.defaults)
        await next.session.start()

        #expect(next.session.onboarding != nil)
    }

    @Test func someoneWhoUsedTheAppBeforeOnboardingExistedSkipsIt() async {
        let app = SessionHarness(signedIn: Credential(token: "kept", userID: accountID))

        await app.session.start()

        #expect(app.user?.userID == accountID)
        #expect(app.session.onboarding == nil)
    }
}

@MainActor
struct OnboardingChoiceTests {
    @Test func feedsAreChosenAndLeftOutByTappingThem() {
        let onboarding = Onboarding()

        onboarding.tap(feed, isAccountUser: false)
        onboarding.tap(otherFeed, isAccountUser: false)
        #expect(onboarding.chosen == [feed, otherFeed])

        onboarding.tap(feed, isAccountUser: false)
        #expect(onboarding.chosen == [otherFeed])
    }

    @Test func aGuestIsAskedAboutANewsletterEveryTime() {
        let onboarding = Onboarding()
        onboarding.tap(feed, isAccountUser: false)

        for _ in 1...2 {
            onboarding.tap(newsletter, isAccountUser: false)
            #expect(onboarding.asking == newsletter)

            onboarding.stopAsking()
            #expect(onboarding.asking == nil)
            // RSS만 구독하기
            #expect(onboarding.chosen == [feed])
        }
    }

    @Test func anAccountUserChoosesANewsletterWithoutBeingAsked() {
        let onboarding = Onboarding()

        onboarding.tap(newsletter, isAccountUser: true)

        #expect(onboarding.asking == nil)
        #expect(onboarding.chosen == [newsletter])
    }
}

@MainActor
struct OnboardingSignInTests {
    private func guest() async throws -> (SessionHarness, Onboarding) {
        let app = SessionHarness()
        app.server["POST /v1/sessions/apple"] = token("account-token")
        await app.session.start()
        await app.settle()
        return (app, try #require(app.session.onboarding))
    }

    @Test func signingUpForANewsletterReturnsWithItChosen() async throws {
        let (app, onboarding) = try await guest()
        onboarding.tap(feed, isAccountUser: false)
        onboarding.tap(newsletter, isAccountUser: false)
        onboarding.signUp(for: newsletter)
        #expect(onboarding.chosen == [feed])
        // The guest becomes an Account User, and stays the same user.
        app.server["GET /v1/me"] = me(guestID, linked: true)

        try await app.session.signIn(with: .apple, idToken: "id-token")

        #expect(app.session.onboarding === onboarding)
        #expect(onboarding.chosen == [feed, newsletter])
        #expect(onboarding.isSignedIn)
        #expect(!onboarding.startsByItself)
    }

    @Test(arguments: [[], [feed]])
    func signingInToAnExistingAccountStartsRightAway(chosen: [Onboarding.Source]) async throws {
        let (app, onboarding) = try await guest()
        chosen.forEach { onboarding.tap($0, isAccountUser: false) }
        onboarding.signIn()
        app.server["GET /v1/me"] = me(accountID, linked: true)

        try await app.session.signIn(with: .apple, idToken: "id-token")

        #expect(app.user?.userID == accountID)
        #expect(onboarding.chosen == chosen)
        #expect(onboarding.startsByItself)
    }

    @Test func aNewAccountStillHasToChooseASource() async throws {
        let (app, onboarding) = try await guest()
        onboarding.signIn()
        app.server["GET /v1/me"] = me(guestID, linked: true)

        try await app.session.signIn(with: .apple, idToken: "id-token")

        #expect(!onboarding.startsByItself)
    }

    @Test func anAccountThatCannotBeToldYetStillHasToChooseASource() async throws {
        let (app, onboarding) = try await guest()
        app.server["GET /v1/me"] = .status(503)

        try await app.session.signIn(with: .apple, idToken: "id-token")

        #expect(!onboarding.startsByItself)
    }

    @Test func aSignInTheAPITakesBackStartsOnboardingOver() async throws {
        let (app, _) = try await guest()
        app.server.replies["GET /v1/me"] = [.status(401), me(guestID)]

        try await app.session.signIn(with: .apple, idToken: "id-token")

        #expect(app.isSignedOut)
        let onboarding = try #require(app.session.onboarding)
        #expect(!onboarding.isSignedIn)
        #expect(!onboarding.startsByItself)
    }

    @Test func aNewsletterTurnedDownAfterAnUnfinishedSignUpStaysOut() async throws {
        let (app, onboarding) = try await guest()
        onboarding.tap(feed, isAccountUser: false)
        onboarding.tap(newsletter, isAccountUser: false)
        onboarding.signUp(for: newsletter)
        onboarding.tap(newsletter, isAccountUser: false)
        onboarding.stopAsking()
        app.server["GET /v1/me"] = me(guestID, linked: true)

        try await app.session.signIn(with: .apple, idToken: "id-token")

        #expect(onboarding.chosen == [feed])
    }
}

@MainActor
struct OnboardingSubscribeTests {
    @Test func everyChosenSourceBecomesASubscriptionWithoutPastArticles() async throws {
        let app = try Harness()
        await app.launch()
        app.server[subscribeFeed] = subscribedFeed
        app.server[subscribeNewsletter] = subscribedNewsletter
        let onboarding = Onboarding()
        onboarding.tap(newsletter, isAccountUser: true)
        onboarding.tap(feed, isAccountUser: true)

        #expect(try await onboarding.subscribe(with: app.coordinator) == .done)

        #expect(try app.all(RssSubscription.self).map(\.url) == ["https://a.test/rss"])
        #expect(app.server.bodies[subscribeFeed]?.first?.contains("\"importCount\" : 0") == true)
        #expect(try app.all(NewsletterSubscription.self).map(\.newsletterID) == ["n"])
    }

    @Test func aNewsletterWaitsForThePersonalAddressAndIsThenSubscribed() async throws {
        let app = try Harness()
        await app.launch()
        app.server[subscribeFeed] = subscribedFeed
        app.server.replies[subscribeNewsletter] = [problem(409, "먼저 받을 주소를 만들어 주세요."), subscribedNewsletter]
        let onboarding = Onboarding()
        onboarding.tap(feed, isAccountUser: true)
        onboarding.tap(newsletter, isAccountUser: true)

        #expect(try await onboarding.subscribe(with: app.coordinator) == .needsAddress)
        #expect(try await onboarding.subscribe(with: app.coordinator) == .done)

        #expect(app.server.count(subscribeFeed) == 1)
        #expect(app.server.count(subscribeNewsletter) == 2)
    }

    @Test func aFailedFeedIsToldBeforeAskingForTheAddress() async throws {
        let app = try Harness()
        await app.launch()
        app.server[subscribeFeed] = problem(502, "피드를 가져오지 못했어요.")
        app.server[subscribeNewsletter] = problem(409, "먼저 받을 주소를 만들어 주세요.")
        let onboarding = Onboarding()
        onboarding.tap(feed, isAccountUser: true)
        onboarding.tap(newsletter, isAccountUser: true)

        await #expect(throws: ActionFailure(message: "A: 피드를 가져오지 못했어요.", status: 502)) {
            try await onboarding.subscribe(with: app.coordinator)
        }
    }

    @Test func aSourceThatFailsIsNamedAndCanBeLeftOut() async throws {
        let app = try Harness()
        await app.launch()
        app.server.replies[subscribeFeed] = [problem(502, "피드를 가져오지 못했어요."), subscribedFeed]
        let onboarding = Onboarding()
        onboarding.tap(otherFeed, isAccountUser: false)
        onboarding.tap(feed, isAccountUser: false)

        await #expect(throws: ActionFailure(message: "B: 피드를 가져오지 못했어요.", status: 502)) {
            try await onboarding.subscribe(with: app.coordinator)
        }
        // What is subscribed already stays chosen.
        onboarding.tap(feed, isAccountUser: false)
        onboarding.tap(otherFeed, isAccountUser: false)
        #expect(onboarding.chosen == [feed])

        #expect(try await onboarding.subscribe(with: app.coordinator) == .done)
        #expect(app.server.count(subscribeFeed) == 2)
    }
}
