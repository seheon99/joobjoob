import Foundation
import SwiftData
import Testing

@testable import Joobjoob

@MainActor
struct SyncDatasetTests {
    @Test func theLibraryIsStoredWithEachNewsletterArticlesLetter() async throws {
        let app = try Harness()
        app.server["GET /v1/library"] = library(
            picked: [article(1, kind: "newsletter")], read: [article(2)],
            discarded: [article(3, kind: "newsletter")])
        app.server[letterRoute(1)] = .ok(#"{"html":"<p>Hello</p>","text":"Hello"}"#)
        app.server[letterRoute(3)] = .status(404)

        await app.launch()

        let stored = try app.all(Article.self).sorted { $0.url < $1.url }
        #expect(stored.map(\.id) == [articleID(1), articleID(2), articleID(3)])
        #expect(stored.map(\.isDiscarded) == [false, false, true])
        #expect(stored.map(\.isRead) == [false, true, false])
        #expect(stored.map(\.letterHTML) == ["<p>Hello</p>", nil, nil])
        #expect(stored.map(\.letterText) == ["Hello", nil, nil])
        #expect(app.server.count(letterRoute(2)) == 0)
        #expect(app.coordinator.failure(of: .library) == nil)
        #expect(app.server.tokens == ["Bearer secret"])
    }

    @Test func aLibraryArticleIsStoredWithTheImageAddressOfItsSource() async throws {
        let app = try Harness()
        app.server["GET /v1/library"] = library(
            picked: [article(1, kind: "newsletter", sourceImage: "/v1/source-images/news.hada.io.png"), article(2)],
            discarded: [article(3, sourceImage: "/v1/source-images/f.test.png")])
        app.server[letterRoute(1)] = .status(404)

        await app.launch()

        let stored = try app.all(Article.self).sorted { $0.url < $1.url }
        // A path on the API is stored as a whole address; a source may have none.
        #expect(stored.map(\.sourceImageURL) == [
            baseURL.appending(path: "v1/source-images/news.hada.io.png").absoluteString,
            nil,
            baseURL.appending(path: "v1/source-images/f.test.png").absoluteString,
        ])
    }

    @Test func subscriptionsCatalogsAndAccountAreStored() async throws {
        let app = try Harness()
        app.server["GET /v1/subscriptions"] = .ok("""
            {"subscriptions":[
              {"kind":"NEWSLETTER","newsletterId":"geek-news","name":"GeekNews","state":"NEEDS_ACTION",
               "actions":["RETRY"],"signup":{"url":"https://n.test/join","address":"a@j.test"}},
              {"kind":"REQUEST","id":"\(articleID(9).uuidString)","nameOrUrl":"Some letter","status":"DECLINED",
               "reason":"No"}]}
            """)
        app.server["GET /v1/rss-subscriptions"] = .ok("""
            {"subscriptions":[{"id":"\(articleID(8).uuidString)","url":"https://f.test/rss","title":"Feed"}]}
            """)
        app.server["GET /v1/mail"] = .ok("""
            {"mails":[{"id":"\(articleID(7).uuidString)","from":"x@y.test","receivedAt":"2026-12-01T09:00:00Z"}]}
            """)
        app.server["GET /v1/newsletters"] = .ok("""
            {"newsletters":[
              {"id":"b","name":"B","description":"second","signupUrl":"https://b.test"},
              {"id":"a","name":"A","description":"first","signupUrl":"https://a.test","state":"ACTIVE"}]}
            """)
        app.server["GET /v1/rss-catalog"] = .ok(#"{"feeds":[{"url":"https://f.test/rss","title":"Feed","imageUrl":"/v1/source-images/f.test.png"}]}"#)
        app.server["GET /v1/me"] = .ok("""
            {"id":"\(articleID(6).uuidString)","linked":true,"provider":"google","name":"Seo"}
            """)
        app.server["GET /v1/address"] = .ok(#"{"address":"abc.xy@j.test","handle":"abc.xy"}"#)
        app.server["GET /v1/identities"] = .ok("""
            {"identities":[{"id":"\(articleID(5).uuidString)","provider":"google","name":"Seo"}]}
            """)

        await app.launch()

        let newsletter = try #require(try app.all(NewsletterSubscription.self).first)
        #expect(newsletter.state == .needsAction)
        #expect(newsletter.actions == [.retry])
        #expect(newsletter.signup?.address == "a@j.test")
        let request = try #require(try app.all(NewsletterRequest.self).first)
        #expect(request.status == .declined)
        #expect(request.reason == "No")
        #expect(try app.all(RssSubscription.self).map(\.title) == ["Feed"])
        #expect(try app.all(Mail.self).map(\.from) == ["x@y.test"])
        #expect(try app.all(CatalogNewsletter.self).sorted { $0.position < $1.position }.map(\.id) == ["b", "a"])
        // A path on the API is stored as a whole address; a source may have none.
        #expect(try app.all(CatalogFeed.self).map(\.imageURL) == [
            baseURL.appending(path: "v1/source-images/f.test.png").absoluteString
        ])
        #expect(try app.all(CatalogNewsletter.self).allSatisfy { $0.imageURL == nil })
        let user = try #require(try app.all(User.self).first)
        #expect(user.isLinked)
        #expect(user.provider == .google)
        #expect(try app.all(SignInMethod.self).map(\.name) == ["Seo"])
        #expect(try app.all(PersonalAddress.self).map(\.handle) == ["abc.xy"])
        #expect(Set(try app.all(SyncRecord.self).map(\.dataset)) == ["library", "subscriptions", "catalogs", "account"])
    }

    @Test func aGuestsAccountHasNoPersonalAddress() async throws {
        let app = try Harness()

        await app.launch()

        #expect(try app.all(User.self).map(\.isLinked) == [false])
        #expect(app.server.count("GET /v1/address") == 0)
        #expect(app.server.count("GET /v1/identities") == 0)
    }

    @Test func aDatasetIsSyncedOncePerProcess() async throws {
        let app = try Harness()

        await app.launch()
        let requests = app.server.requests.count
        await app.foreground()
        app.path.set(false)
        app.path.set(true)
        app.coordinator.retry(.library)
        await app.coordinator.settled()

        #expect(app.server.requests.count == requests)
    }

    /// What a new process does with the store an old one left.
    @Test func aSyncReplacesTheWholeStoredList() async throws {
        let app = try Harness()
        app.server["GET /v1/library"] = library(
            picked: [article(1, kind: "newsletter"), article(2, title: "Old")])
        app.server[letterRoute(1)] = .ok(#"{"text":"Hello"}"#)
        await app.launch()

        app.server["GET /v1/library"] = library(
            picked: [article(2, title: "New"), article(3)], discarded: [article(1, kind: "newsletter")])
        let next = SyncCoordinator(
            baseURL: baseURL, token: "secret", store: app.store, transport: app.server,
            pathMonitor: FakePathMonitor(), clock: app.clock)
        next.start()
        await next.settled()

        var stored = try app.all(Article.self).sorted { $0.url < $1.url }
        #expect(stored.map(\.title) == ["Title", "New", "Title"])
        #expect(stored.map(\.isDiscarded) == [true, false, false])
        #expect(stored[0].letterText == "Hello")
        // A letter is mail: it never changes, so a stored one isn't fetched again.
        #expect(app.server.count(letterRoute(1)) == 1)

        app.server["GET /v1/library"] = library(picked: [article(3)])
        let last = SyncCoordinator(
            baseURL: baseURL, token: "secret", store: app.store, transport: app.server,
            pathMonitor: FakePathMonitor(), clock: app.clock)
        last.start()
        await last.settled()

        stored = try app.all(Article.self)
        #expect(stored.map(\.id) == [articleID(3)])
    }

    @Test func eachUserHasAStoreFileThatDeletingRemoves() async throws {
        let directory = URL.temporaryDirectory.appending(path: UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: directory) }
        let stores = UserStores(directory: directory)
        let first = articleID(1)
        let second = articleID(2)
        for user in [first, second] {
            let context = ModelContext(try stores.container(for: user))
            context.insert(RssSubscription(id: user, url: "https://f.test", title: "Feed", position: 0))
            try context.save()
        }

        try stores.delete(first)

        #expect(try ModelContext(stores.container(for: first)).fetchCount(FetchDescriptor<RssSubscription>()) == 0)
        #expect(try ModelContext(stores.container(for: second)).fetchCount(FetchDescriptor<RssSubscription>()) == 1)
        try stores.delete(first)
        #expect(!FileManager.default.fileExists(atPath: directory.appending(path: first.uuidString).path))
        try stores.delete(first)
    }
}
