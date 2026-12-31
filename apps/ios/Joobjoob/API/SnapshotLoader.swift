import Foundation
import OpenAPIRuntime
import SwiftData

/// Writes a fetched dataset to the store, or wherever it lives.
typealias ApplySnapshot = @MainActor (ModelContext) throws -> Void

/// Fetches the stored datasets and turns them into the app's models. Nothing is written until everything a dataset
/// needs has arrived.
@MainActor
final class SnapshotLoader {
    private struct Body {
        var html: String?
        var text: String?
    }

    private let baseURL: URL
    private let client: Client
    private let store: ModelContainer
    /// Letters this process has fetched, so a retry doesn't ask for them again.
    private var letters: [UUID: Body] = [:]

    init(baseURL: URL, client: Client, store: ModelContainer) {
        self.baseURL = baseURL
        self.client = client
        self.store = store
    }

    func library() async throws -> ApplySnapshot {
        let library = try await client.libraryLibrary().ok.body.json
        let decided =
            library.picked.map { ($0, false, false) } + library.read.map { ($0, false, true) }
            + library.discarded.map { ($0, true, false) }

        let stored = try store.mainContext.fetch(FetchDescriptor<Article>())
        for article in stored where article.letterHTML != nil || article.letterText != nil {
            letters[article.id] = Body(html: article.letterHTML, text: article.letterText)
        }
        for (article, _, _) in decided where SourceKind(server: article.source.kind) == .newsletter {
            let id = try uuid(article.id)
            if letters[id] == nil {
                letters[id] = try await letter(of: id)
            }
        }

        let articles = try decided.map { article, isDiscarded, isRead in
            let id = try uuid(article.id)
            return (article, id, isDiscarded, isRead, letters[id])
        }
        return { context in
            try replace(Article.self, in: context) {
                articles.map { article, id, isDiscarded, isRead, letter in
                    Article(
                        id: id, title: article.title, summary: article.summary, url: article.url,
                        imageURL: article.imageUrl, publishedAt: article.publishedAt, isAd: article.ad,
                        sourceKind: SourceKind(server: article.source.kind), sourceTitle: article.source.title,
                        sourceImageURL: self.imageURL(article.source.imageUrl),
                        feedID: article.source.feedId.flatMap(UUID.init(uuidString:)), isDiscarded: isDiscarded,
                        isRead: isRead, decidedAt: article.decidedAt, letterHTML: letter?.html,
                        letterText: letter?.text)
                }
            }
        }
    }

    /// Nil when the article has no letter, and when the server fails on this one: its article is stored without it,
    /// and as no letter is stored, a later process asks again. What would fail any letter is thrown.
    private func letter(of article: UUID) async throws -> Body? {
        do {
            let letter = try await client.letterRead(path: .init(id: article.uuidString)).ok.body.json
            return Body(html: letter.html, text: letter.text)
        } catch {
            // Signed out, told to wait, or unreachable behind its gateway.
            guard let answer = cause(of: error) as? HTTPFailure, ![401, 429, 502, 503, 504].contains(answer.status)
            else { throw error }
            return nil
        }
    }

    func subscriptions() async throws -> ApplySnapshot {
        async let list = client.newsletterSubscriptions().ok.body.json.subscriptions
        async let feeds = client.rssSubscriptionSubscriptions().ok.body.json.subscriptions
        async let mails = client.mailListMail().ok.body.json.mails
        let (items, rss, mail) = try await (list, feeds, mails)

        var newsletters: [(Int, Components.Schemas.NewsletterSubscriptionEntry.Value2Payload)] = []
        var requests: [(Int, UUID, String, NewsletterRequestStatus, Components.Schemas.NewsletterRequestEntry)] = []
        for (position, item) in items.enumerated() {
            switch item {
            case .newsletter(let entry):
                newsletters.append((position, entry.value2))
            case .request(let entry):
                let status = try required(entry.value2.status.flatMap { .init(rawValue: $0.rawValue) })
                    as NewsletterRequestStatus
                requests.append(
                    (position, try uuid(required(entry.value2.id)), try required(entry.value2.nameOrUrl), status, entry))
            }
        }
        let subscriptions = try newsletters.map { position, entry in
            (
                position, try required(entry.newsletterId), try required(entry.name),
                try required(entry.state.flatMap { SubscriptionState(rawValue: $0.rawValue) }), entry
            )
        }
        let rssIDs = try rss.map { (try uuid($0.id), $0) }
        let mailIDs = try mail.map { (try uuid($0.id), $0) }

        return { context in
            try replace(NewsletterSubscription.self, in: context) {
                subscriptions.map { position, id, name, state, entry in
                    let subscription = NewsletterSubscription(
                        newsletterID: id, name: name, state: state, position: position)
                    subscription.take(entry)
                    return subscription
                }
            }
            try replace(NewsletterRequest.self, in: context) {
                requests.map { position, id, nameOrUrl, status, entry in
                    NewsletterRequest(
                        id: id, nameOrUrl: nameOrUrl, status: status, newsletterID: entry.value2.newsletterId,
                        name: entry.value2.name, reason: entry.value2.reason, position: position)
                }
            }
            try replace(RssSubscription.self, in: context) {
                rssIDs.enumerated().map { position, feed in
                    RssSubscription(id: feed.0, url: feed.1.url, title: feed.1.title, position: position)
                }
            }
            try replace(Mail.self, in: context) {
                mailIDs.map { id, mail in
                    Mail(id: id, from: mail.from, subject: mail.subject, receivedAt: mail.receivedAt)
                }
            }
        }
    }

    func catalogs() async throws -> ApplySnapshot {
        async let newsletterCatalog = client.newsletterCatalog().ok.body.json.newsletters
        async let rssCatalog = client.rssSubscriptionCatalog().ok.body.json.feeds
        let (newsletters, feeds) = try await (newsletterCatalog, rssCatalog)

        return { context in
            try replace(CatalogNewsletter.self, in: context) {
                newsletters.enumerated().map { position, entry in
                    CatalogNewsletter(
                        id: entry.id, name: entry.name, summary: entry.description, signupPageURL: entry.signupUrl,
                        imageURL: self.imageURL(entry.imageUrl),
                        state: entry.state.flatMap { .init(rawValue: $0.rawValue) }, lastError: entry.lastError,
                        signup: entry.signup.map(manualSignup), position: position)
                }
            }
            try replace(CatalogFeed.self, in: context) {
                feeds.enumerated().map { position, feed in
                    CatalogFeed(
                        url: feed.url, title: feed.title, summary: feed.description,
                        imageURL: self.imageURL(feed.imageUrl), position: position)
                }
            }
        }
    }

    /// The API gives a path of its own.
    private func imageURL(_ path: String?) -> String? {
        path.flatMap { URL(string: $0, relativeTo: baseURL)?.absoluteString }
    }

    func account() async throws -> ApplySnapshot {
        let me = try await client.sessionMe().ok.body.json
        let id = UserIdentifier.localID(me.id)
        let address = me.linked ? try await personalAddress() : nil
        let identities = me.linked ? try await client.identityList().ok.body.json.identities : []
        let storeMethods = try storingSignInMethods(identities)

        return { context in
            try replace(User.self, in: context) {
                [User(id: id, isLinked: me.linked, provider: me.provider.map(SignInProvider.init(server:)), name: me.name)]
            }
            try storeMethods(context)
            try replace(PersonalAddress.self, in: context) {
                address.map {
                    [PersonalAddress(handle: $0.handle, address: $0.address, displayName: $0.displayName)]
                } ?? []
            }
        }
    }

    /// Nil when none has been made.
    private func personalAddress() async throws -> Components.Schemas.Address? {
        do {
            return try await client.personalAddressAddress().ok.body.json
        } catch where (cause(of: error) as? HTTPFailure)?.status == 404 {
            return nil
        }
    }
}

/// Puts `identities`, listed oldest first, in the place of the stored sign-in methods.
func storingSignInMethods(_ identities: [Components.Schemas.Identity]) throws -> ApplySnapshot {
    let methods = try identities.map { (try uuid($0.id), $0) }
    return { context in
        try replace(SignInMethod.self, in: context) {
            methods.enumerated().map { position, method in
                SignInMethod(
                    id: method.0, provider: SignInProvider(server: method.1.provider), email: method.1.email,
                    name: method.1.name, position: position)
            }
        }
    }
}

/// Deletes row by row: `ModelContext.delete(model:)` writes straight to the store, outside the transaction.
@MainActor
private func replace<Model: PersistentModel>(_: Model.Type, in context: ModelContext, with models: () -> [Model])
    throws
{
    for old in try context.fetch(FetchDescriptor<Model>()) {
        context.delete(old)
    }
    models().forEach(context.insert)
}

extension NewsletterSubscription {
    /// What the server's entry says about the subscription, beside its name and state.
    func take(_ entry: Components.Schemas.NewsletterSubscriptionEntry.Value2Payload) {
        lastError = entry.lastError
        latestLetterAt = entry.latestLetterAt
        unsubscribeURL = entry.unsubscribeUrl
        actions = (entry.actions ?? []).compactMap { SubscriptionAction(rawValue: $0.rawValue) }
        signup = entry.signup.map(manualSignup)
    }
}

func manualSignup(_ signup: Components.Schemas.Signup) -> ManualSignup {
    ManualSignup(url: signup.url, address: signup.address, displayName: signup.displayName)
}

/// An answer the contract doesn't allow.
private struct UnreadableAnswer: Error {}

private func required<Value>(_ value: Value?) throws -> Value {
    guard let value else { throw UnreadableAnswer() }
    return value
}

private func uuid(_ text: String) throws -> UUID {
    try required(UUID(uuidString: text))
}
