import Foundation
import SwiftData
import Testing

@testable import Joobjoob

private let feedID = articleID(1)
private let subscribed = #"{"id":"\#(feedID.uuidString)","url":"https://a.test/rss","title":"A"}"#

@MainActor
struct RssSubscriptionActionTests {
    @Test func subscribingStoresTheFeedWithoutARefetch() async throws {
        let harness = try Harness()
        await harness.launch()
        harness.server["POST /v1/rss-subscriptions"] = Reply(status: 201, json: subscribed)

        try await harness.coordinator.subscribeFeed(url: "https://a.test/rss", importCount: 3)
        await harness.foreground()

        #expect(try harness.all(RssSubscription.self).map(\.id) == [feedID])
        #expect(harness.server.bodies["POST /v1/rss-subscriptions"]?.first?.contains("\"importCount\" : 3") == true)
        #expect(harness.server.count("GET /v1/rss-subscriptions") == 1)
    }

    @Test func aChangedFeedIsToldApartSoItCanBeCheckedAgain() async throws {
        let harness = try Harness()
        harness.server["POST /v1/rss-subscriptions"] = problem(409, "피드가 바뀌었어요.")

        await #expect(throws: ActionFailure(message: "피드가 바뀌었어요.", status: 409)) {
            try await harness.coordinator.subscribeFeed(url: "https://a.test/rss", importCount: 3)
        }
        #expect(try harness.all(RssSubscription.self).isEmpty)
    }

    @Test func unsubscribingRemovesTheStoredFeed() async throws {
        let harness = try Harness()
        harness.server["GET /v1/rss-subscriptions"] = .ok(#"{"subscriptions":[\#(subscribed)]}"#)
        await harness.launch()
        harness.server["DELETE /v1/rss-subscriptions/\(feedID.uuidString)"] = .status(204)

        try await harness.coordinator.unsubscribeFeed(feedID)

        #expect(try harness.all(RssSubscription.self).isEmpty)
    }

    @Test func aFailedUnsubscribeKeepsTheStoredFeed() async throws {
        let harness = try Harness()
        harness.server["GET /v1/rss-subscriptions"] = .ok(#"{"subscriptions":[\#(subscribed)]}"#)
        await harness.launch()
        harness.server["DELETE /v1/rss-subscriptions/\(feedID.uuidString)"] = problem(503, "잠시 후 다시 시도해 주세요.")

        await #expect(throws: ActionFailure(message: "잠시 후 다시 시도해 주세요.", status: 503)) {
            try await harness.coordinator.unsubscribeFeed(feedID)
        }

        #expect(try harness.all(RssSubscription.self).map(\.id) == [feedID])
    }
}

@MainActor
struct NewsletterActionTests {
    private let catalog = Reply.ok(
        #"{"newsletters":[{"id":"b","name":"B","description":"d","signupUrl":"https://b.test"}]}"#)

    @Test func subscribingUpdatesTheCatalogAndTheList() async throws {
        let harness = try Harness()
        harness.server["GET /v1/newsletters"] = catalog
        await harness.launch()
        harness.server["POST /v1/newsletter-subscriptions"] = .ok("""
            {"id":"b","name":"B","description":"d","signupUrl":"https://b.test","state":"NEEDS_ACTION",
             "signup":{"url":"https://b.test","address":"me-x@a.test"}}
            """)

        try await harness.coordinator.subscribeNewsletter("b")

        #expect(try harness.all(CatalogNewsletter.self).map(\.state) == [.needsAction])
        let stored = try #require(try harness.all(NewsletterSubscription.self).first)
        #expect(stored.state == .needsAction)
        #expect(stored.actions == [.retry])
        #expect(stored.signup?.address == "me-x@a.test")
    }

    @Test func recordingAnUnsubscriptionTakesTheServersEntry() async throws {
        let harness = try Harness()
        harness.server["GET /v1/newsletters"] = catalog
        harness.server["GET /v1/subscriptions"] = .ok("""
            {"subscriptions":[{"kind":"NEWSLETTER","newsletterId":"b","name":"B","state":"ACTIVE",
             "unsubscribeUrl":"https://b.test/u","actions":["UNSUBSCRIBE"]}]}
            """)
        await harness.launch()
        harness.server["POST /v1/newsletter-subscriptions/b/unsubscribed"] = .ok("""
            {"kind":"NEWSLETTER","newsletterId":"b","name":"B","state":"UNSUBSCRIBED","actions":["RETRY"]}
            """)

        try await harness.coordinator.markUnsubscribed("b")

        #expect(try harness.all(NewsletterSubscription.self).map(\.state) == [.unsubscribed])
        #expect(try harness.all(NewsletterSubscription.self).map(\.actions) == [[.retry]])
        #expect(try harness.all(CatalogNewsletter.self).map(\.state) == [.unsubscribed])
    }

    @Test func aRequestJoinsTheList() async throws {
        let harness = try Harness()
        await harness.launch()
        harness.server["POST /v1/newsletter-requests"] = Reply(status: 201, json: """
            {"kind":"REQUEST","id":"\(articleID(2).uuidString)","nameOrUrl":"N","status":"REQUESTED"}
            """)

        try await harness.coordinator.requestNewsletter("N")

        #expect(try harness.all(NewsletterRequest.self).map(\.nameOrUrl) == ["N"])
    }
}

@MainActor
struct AddressActionTests {
    @Test func theIssuedAddressIsStoredAndCanBeRenamed() async throws {
        let harness = try Harness()
        await harness.launch()
        harness.server["POST /v1/address"] = Reply(
            status: 201, json: #"{"handle":"me","address":"17-me@a.test","addressNumber":17,"displayName":"나"}"#)
        harness.server["PATCH /v1/address"] = .ok(#"{"handle":"me","address":"17-me@a.test","addressNumber":17}"#)

        try await harness.coordinator.issueAddress(handle: "me", displayName: "나")
        #expect(try harness.all(PersonalAddress.self).map(\.address) == ["17-me@a.test"])
        #expect(try harness.all(PersonalAddress.self).map(\.displayName) == ["나"])

        try await harness.coordinator.renameAddress("")
        #expect(try harness.all(PersonalAddress.self).map(\.displayName) == [nil])
    }

    @Test func aFailureWithNothingKoreanToSayIsWordedHere() async throws {
        let harness = try Harness()
        harness.server["POST /v1/address"] = problem(400, "Invalid front")

        await #expect(throws: ActionFailure(message: "주소를 만들지 못했어요.", status: 400)) {
            try await harness.coordinator.issueAddress(handle: "me", displayName: "")
        }
    }
}
