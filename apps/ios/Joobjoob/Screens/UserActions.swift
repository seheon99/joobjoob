import Foundation
import OpenAPIRuntime
import SwiftData

/// Why something the user asked for didn't happen, worded for them.
struct ActionFailure: LocalizedError, Equatable {
    let message: String
    var status: Int?

    var errorDescription: String? { message }
}

/// What the screens ask of the server. Each write that succeeds is made to the store too, so nothing is refetched.
/// A store that can't be written is left for the next process's sync.
extension SyncCoordinator {
    /// How many articles of the feed can still be imported, and whether it is already subscribed to.
    func previewFeed(url: String) async throws -> FeedPreview {
        try await asking(String(localized: "피드를 확인하지 못했어요.")) {
            let preview = try await reads.rssSubscriptionPreview(body: .json(.init(url: url))).ok.body.json
            return FeedPreview(
                url: preview.url, title: preview.title, availableArticleCount: Int(preview.availableArticleCount),
                isSubscribed: preview.subscribed)
        }
    }

    func subscribeFeed(url: String, importCount: Int) async throws {
        let feed = try await asking(String(localized: "출처를 추가하지 못했어요.")) {
            let feed = try await reads.rssSubscriptionSubscribe(
                body: .json(.init(importCount: Int32(importCount), url: url))
            ).created.body.json
            guard let id = UUID(uuidString: feed.id) else { throw URLError(.cannotParseResponse) }
            return (id: id, url: feed.url, title: feed.title)
        }
        try? update(.subscriptions) { context in
            let stored = try context.fetch(FetchDescriptor<RssSubscription>())
            guard !stored.contains(where: { $0.id == feed.id }) else { return }
            let position = (stored.map(\.position).max() ?? -1) + 1
            context.insert(RssSubscription(id: feed.id, url: feed.url, title: feed.title, position: position))
        }
    }

    func unsubscribeFeed(_ id: UUID) async throws {
        try await asking(String(localized: "RSS 구독을 해지하지 못했어요.")) {
            _ = try await reads.rssSubscriptionUnsubscribe(path: .init(id: id.uuidString)).noContent
        }
        try? update(.subscriptions) { context in
            for feed in try context.fetch(FetchDescriptor<RssSubscription>()) where feed.id == id {
                context.delete(feed)
            }
        }
    }

    /// Subscribes, or retries a subscription that isn't active.
    func subscribeNewsletter(_ id: String) async throws {
        let entry = try await asking(String(localized: "구독하지 못했어요.")) {
            try await reads.newsletterSubscribe(body: .json(.init(newsletterId: id))).ok.body.json
        }
        guard let state = entry.state.flatMap({ SubscriptionState(rawValue: $0.rawValue) }) else { return }
        updateCatalog(id, state: state, lastError: entry.lastError, signup: entry.signup.map(manualSignup))
        try? update(.subscriptions) { context in
            let subscription = try context.subscription(id, name: entry.name)
            subscription.state = state
            subscription.lastError = entry.lastError
            subscription.signup = entry.signup.map(manualSignup)
            // The answer doesn't list them; this is how the API decides them.
            subscription.actions =
                (state == .active ? [] : [.retry])
                + (subscription.unsubscribeURL != nil && state != .unsubscribed ? [.unsubscribe] : [])
        }
    }

    /// Records that the user went to the newsletter's unsubscribe page.
    func markUnsubscribed(_ id: String) async throws {
        let entry = try await asking(String(localized: "구독 해지를 기록하지 못했어요.")) {
            try await reads.newsletterUnsubscribed(path: .init(newsletterId: id)).ok.body.json.value2
        }
        guard let name = entry.name, let state = entry.state.flatMap({ SubscriptionState(rawValue: $0.rawValue) })
        else { return }
        updateCatalog(id, state: state, lastError: entry.lastError, signup: entry.signup.map(manualSignup))
        try? update(.subscriptions) { context in
            let subscription = try context.subscription(id, name: name)
            subscription.state = state
            subscription.lastError = entry.lastError
            subscription.latestLetterAt = entry.latestLetterAt
            subscription.unsubscribeURL = entry.unsubscribeUrl
            subscription.actions = (entry.actions ?? []).compactMap { SubscriptionAction(rawValue: $0.rawValue) }
            subscription.signup = entry.signup.map(manualSignup)
        }
    }

    func requestNewsletter(_ nameOrUrl: String) async throws {
        let entry = try await asking(String(localized: "요청을 보내지 못했어요.")) {
            try await reads.newsletterRequest(body: .json(.init(nameOrUrl: nameOrUrl))).created.body.json.value2
        }
        guard let id = entry.id.flatMap(UUID.init(uuidString:)), let text = entry.nameOrUrl,
            let status = entry.status.flatMap({ NewsletterRequestStatus(rawValue: $0.rawValue) })
        else { return }
        try? update(.subscriptions) { context in
            let stored = try context.fetch(FetchDescriptor<NewsletterRequest>())
            guard !stored.contains(where: { $0.id == id }) else { return }
            context.insert(
                NewsletterRequest(
                    id: id, nameOrUrl: text, status: status,
                    position: (stored.map(\.position).max() ?? -1) + 1))
        }
    }

    func readMail(_ id: UUID) async throws -> (html: String?, text: String?) {
        try await asking(String(localized: "메일을 열지 못했어요.")) {
            let mail = try await reads.mailListRead(path: .init(id: id.uuidString)).ok.body.json
            return (mail.html, mail.text)
        }
    }

    /// The random parts offered for a front part, and the name to suggest.
    func addressOptions(front: String) async throws -> (backs: [String], displayName: String?) {
        try await asking(String(localized: "주소 후보를 불러오지 못했어요.")) {
            let options = try await reads.personalAddressOptions(query: .init(front: front)).ok.body.json
            return (options.backs, options.displayName)
        }
    }

    func issueAddress(front: String, back: String, displayName: String) async throws {
        let address = try await asking(String(localized: "주소를 만들지 못했어요.")) {
            try await reads.personalAddressIssue(
                body: .json(.init(back: back, displayName: displayName, front: front))
            ).created.body.json
        }
        store(address)
    }

    func renameAddress(_ displayName: String) async throws {
        let address = try await asking(String(localized: "이름을 바꾸지 못했어요.")) {
            try await reads.personalAddressRename(body: .json(.init(displayName: displayName))).ok.body.json
        }
        store(address)
    }

    private func store(_ address: Components.Schemas.Address) {
        try? update(.account) { context in
            try context.fetch(FetchDescriptor<PersonalAddress>()).forEach(context.delete)
            context.insert(
                PersonalAddress(
                    handle: address.handle, address: address.address, displayName: address.displayName))
        }
    }

    private func updateCatalog(_ id: String, state: SubscriptionState, lastError: String?, signup: ManualSignup?) {
        try? update(.catalogs) { context in
            for newsletter in try context.fetch(FetchDescriptor<CatalogNewsletter>()) where newsletter.id == id {
                newsletter.state = state
                newsletter.lastError = lastError
                newsletter.signup = signup
            }
        }
    }

    /// Runs a request and words its failure: with what the API says where that is Korean, else with `fallback`.
    private func asking<Value>(_ fallback: String, _ request: () async throws -> Value) async throws -> Value {
        do {
            return try await request()
        } catch {
            let answer = cause(of: error) as? HTTPFailure
            // Some of the API's details are English.
            let detail = answer?.detail.flatMap { $0.contains(/\p{Hangul}/) ? $0 : nil }
            throw ActionFailure(message: detail ?? fallback, status: answer?.status)
        }
    }
}

struct FeedPreview: Identifiable, Equatable {
    var url: String
    var title: String
    var availableArticleCount: Int
    var isSubscribed: Bool

    var id: String { url }
}

extension ModelContext {
    /// The stored subscription, or a new one in its place by name, as the server lists them.
    fileprivate func subscription(_ id: String, name: String) throws -> NewsletterSubscription {
        let stored = try fetch(FetchDescriptor<NewsletterSubscription>(sortBy: [SortDescriptor(\.position)]))
        if let found = stored.first(where: { $0.newsletterID == id }) { return found }
        let new = NewsletterSubscription(newsletterID: id, name: name, state: .requested, position: 0)
        insert(new)
        var ordered = stored
        ordered.insert(new, at: stored.firstIndex { $0.name > name } ?? stored.count)
        for (position, subscription) in ordered.enumerated() {
            subscription.position = position
        }
        return new
    }
}
