import Foundation
import Observation

/// A new user's first choice of sources. `AppSession` keeps it until it is finished, across the sign-in it may take.
@MainActor
@Observable
final class Onboarding {
    /// A Catalog source; `id` is a feed's address or a newsletter's ID.
    struct Source: Hashable {
        let kind: SourceKind
        let id: String
        let name: String
    }

    enum Outcome {
        case done
        /// A newsletter needs the account's personal address first; then subscribe again.
        case needsAddress
    }

    private(set) var chosen: [Source] = []
    /// The newsletter a Guest User tapped, while they are asked whether to sign up for it.
    private(set) var asking: Source?
    private(set) var isSignedIn = false
    /// Signed in to an account, so there is nothing left to choose.
    private(set) var startsByItself = false

    /// Chosen once the user has an account.
    @ObservationIgnored private var awaitingAccount: Source?
    @ObservationIgnored private var subscribed: Set<Source> = []

    /// Chooses a source or leaves it out again. A newsletter takes an account (ADR 0005), so a Guest User is asked.
    func tap(_ source: Source, isAccountUser: Bool) {
        if let index = chosen.firstIndex(of: source) {
            if !subscribed.contains(source) { chosen.remove(at: index) }
        } else if source.kind == .newsletter, !isAccountUser {
            asking = source
        } else {
            chosen.append(source)
        }
    }

    func stopAsking() {
        asking = nil
    }

    /// The user is going to sign up to subscribe to `newsletter`.
    func signUp(for newsletter: Source) {
        awaitingAccount = newsletter
    }

    /// The user is going to sign in to an account they have.
    func signIn() {
        awaitingAccount = nil
    }

    func signedIn(isNewAccount: Bool) {
        isSignedIn = true
        // Another user's subscriptions, unless the guest became the account.
        subscribed = []
        if let awaitingAccount {
            chosen.append(awaitingAccount)
            self.awaitingAccount = nil
        } else {
            startsByItself = !(isNewAccount && chosen.isEmpty)
        }
    }

    /// Subscribes to every chosen source, RSS first. The ones that fail don't hold back the rest, and calling it again
    /// tries only them.
    func subscribe(with sync: SyncCoordinator) async throws -> Outcome {
        var failure: ActionFailure?
        for source in chosen.filter({ $0.kind == .rss }) + chosen.filter({ $0.kind == .newsletter })
        where !subscribed.contains(source) {
            do {
                switch source.kind {
                case .rss: try await sync.subscribeFeed(url: source.id, importCount: 0)
                case .newsletter: try await sync.subscribeNewsletter(source.id)
                }
                subscribed.insert(source)
            } catch let error as ActionFailure {
                if source.kind == .newsletter, error.status == 409 { return .needsAddress }
                failure = failure ?? ActionFailure(message: "\(source.name): \(error.message)", status: error.status)
            }
        }
        if let failure { throw failure }
        return .done
    }
}
