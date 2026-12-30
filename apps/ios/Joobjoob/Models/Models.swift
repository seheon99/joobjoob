import Foundation
import SwiftData

// What a user's store holds: the last snapshot of each dataset, for views to read with `@Query`. `position` is the
// server's order where it isn't something a view can sort by.

enum SourceKind: String, Codable, Sendable {
    case rss, newsletter

    /// Only a newsletter's article has anything more to it, so an unknown kind is treated as RSS.
    init(server value: String) {
        self = Self(rawValue: value) ?? .rss
    }
}

/// An Article in the Library. `isDiscarded` splits 버린 글 from 챙긴 글, which includes the Read ones.
@Model
final class Article {
    @Attribute(.unique) var id: UUID
    var title: String
    var summary: String?
    var url: String
    var imageURL: String?
    var publishedAt: Date?
    var isAd: Bool
    var sourceKind: SourceKind
    var sourceTitle: String?
    /// The stored image of the article's source, as a whole address.
    var sourceImageURL: String?
    var feedID: UUID?
    var isDiscarded: Bool
    var isRead: Bool
    var decidedAt: Date
    /// The letter a newsletter article came from.
    var letterHTML: String?
    var letterText: String?

    init(
        id: UUID, title: String, summary: String? = nil, url: String, imageURL: String? = nil,
        publishedAt: Date? = nil, isAd: Bool = false, sourceKind: SourceKind, sourceTitle: String? = nil,
        sourceImageURL: String? = nil, feedID: UUID? = nil, isDiscarded: Bool, isRead: Bool = false,
        decidedAt: Date, letterHTML: String? = nil, letterText: String? = nil
    ) {
        self.id = id
        self.title = title
        self.summary = summary
        self.url = url
        self.imageURL = imageURL
        self.publishedAt = publishedAt
        self.isAd = isAd
        self.sourceKind = sourceKind
        self.sourceTitle = sourceTitle
        self.sourceImageURL = sourceImageURL
        self.feedID = feedID
        self.isDiscarded = isDiscarded
        self.isRead = isRead
        self.decidedAt = decidedAt
        self.letterHTML = letterHTML
        self.letterText = letterText
    }
}

enum SubscriptionState: String, Codable {
    case requested = "REQUESTED"
    case confirming = "CONFIRMING"
    case active = "ACTIVE"
    case needsAction = "NEEDS_ACTION"
    case stale = "STALE"
    case unsubscribed = "UNSUBSCRIBED"
}

enum SubscriptionAction: String, Codable {
    case retry = "RETRY"
    case unsubscribe = "UNSUBSCRIBE"
}

enum NewsletterRequestStatus: String, Codable {
    case requested = "REQUESTED"
    case added = "ADDED"
    case declined = "DECLINED"
}

/// What a user needs to sign up for a newsletter by hand.
struct ManualSignup: Codable {
    var url: String
    var address: String
    var displayName: String?
}

@Model
final class NewsletterSubscription {
    @Attribute(.unique) var newsletterID: String
    var name: String
    var state: SubscriptionState
    var lastError: String?
    var latestLetterAt: Date?
    var unsubscribeURL: String?
    var actions: [SubscriptionAction]
    var signup: ManualSignup?
    var position: Int

    init(
        newsletterID: String, name: String, state: SubscriptionState, lastError: String? = nil,
        latestLetterAt: Date? = nil, unsubscribeURL: String? = nil, actions: [SubscriptionAction] = [],
        signup: ManualSignup? = nil, position: Int
    ) {
        self.newsletterID = newsletterID
        self.name = name
        self.state = state
        self.lastError = lastError
        self.latestLetterAt = latestLetterAt
        self.unsubscribeURL = unsubscribeURL
        self.actions = actions
        self.signup = signup
        self.position = position
    }
}

@Model
final class NewsletterRequest {
    @Attribute(.unique) var id: UUID
    var nameOrUrl: String
    var status: NewsletterRequestStatus
    var newsletterID: String?
    var name: String?
    var reason: String?
    var position: Int

    init(
        id: UUID, nameOrUrl: String, status: NewsletterRequestStatus, newsletterID: String? = nil,
        name: String? = nil, reason: String? = nil, position: Int
    ) {
        self.id = id
        self.nameOrUrl = nameOrUrl
        self.status = status
        self.newsletterID = newsletterID
        self.name = name
        self.reason = reason
        self.position = position
    }
}

/// A Subscription to an RSS feed.
@Model
final class RssSubscription {
    @Attribute(.unique) var id: UUID
    var url: String
    var title: String
    var position: Int

    init(id: UUID, url: String, title: String, position: Int) {
        self.id = id
        self.url = url
        self.title = title
        self.position = position
    }
}

/// A Mail that didn't become articles, as listed; its body isn't kept.
@Model
final class Mail {
    @Attribute(.unique) var id: UUID
    var from: String
    var subject: String?
    var receivedAt: Date

    init(id: UUID, from: String, subject: String? = nil, receivedAt: Date) {
        self.id = id
        self.from = from
        self.subject = subject
        self.receivedAt = receivedAt
    }
}

/// A newsletter in the Catalog, with the user's subscription state.
@Model
final class CatalogNewsletter {
    @Attribute(.unique) var id: String
    var name: String
    var summary: String
    var signupPageURL: String
    /// The source's image, served by the API; nil when none is stored there.
    var imageURL: String?
    var state: SubscriptionState?
    var lastError: String?
    var signup: ManualSignup?
    var position: Int

    init(
        id: String, name: String, summary: String, signupPageURL: String, imageURL: String? = nil,
        state: SubscriptionState? = nil, lastError: String? = nil, signup: ManualSignup? = nil, position: Int
    ) {
        self.id = id
        self.name = name
        self.summary = summary
        self.signupPageURL = signupPageURL
        self.imageURL = imageURL
        self.state = state
        self.lastError = lastError
        self.signup = signup
        self.position = position
    }
}

/// An RSS feed in the Catalog.
@Model
final class CatalogFeed {
    @Attribute(.unique) var url: String
    var title: String
    var summary: String?
    /// The source's image, served by the API; nil when none is stored there.
    var imageURL: String?
    var position: Int

    init(url: String, title: String, summary: String? = nil, imageURL: String? = nil, position: Int) {
        self.url = url
        self.title = title
        self.summary = summary
        self.imageURL = imageURL
        self.position = position
    }
}

/// How an Account User signs in.
enum SignInProvider: String, Codable {
    case google, apple, email

    /// One this build doesn't know is shown as the email one is.
    init(server value: String) {
        self = Self(rawValue: value) ?? .email
    }
}

/// One way into an Account User's account; a Guest User has none.
@Model
final class SignInMethod {
    @Attribute(.unique) var id: UUID
    var provider: SignInProvider
    var email: String?
    var name: String?
    var position: Int

    init(id: UUID, provider: SignInProvider, email: String? = nil, name: String? = nil, position: Int) {
        self.id = id
        self.provider = provider
        self.email = email
        self.name = name
        self.position = position
    }
}

/// The user themself: at most one is stored.
@Model
final class User {
    @Attribute(.unique) var id: UUID
    /// An Account User, not a Guest User.
    var isLinked: Bool
    var provider: SignInProvider?
    var name: String?

    init(id: UUID, isLinked: Bool, provider: SignInProvider? = nil, name: String? = nil) {
        self.id = id
        self.isLinked = isLinked
        self.provider = provider
        self.name = name
    }
}

/// At most one is stored; a Guest User has none.
@Model
final class PersonalAddress {
    @Attribute(.unique) var handle: String
    var address: String
    var displayName: String?

    init(handle: String, address: String, displayName: String? = nil) {
        self.handle = handle
        self.address = address
        self.displayName = displayName
    }
}

/// That a dataset has synced, so its snapshot can be shown even when empty. `dataset` is a `SyncDataset`'s raw value.
@Model
final class SyncRecord {
    @Attribute(.unique) var dataset: String

    init(dataset: String) {
        self.dataset = dataset
    }
}
