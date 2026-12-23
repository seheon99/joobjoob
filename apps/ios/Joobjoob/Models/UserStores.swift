import Foundation
import SwiftData

/// One store file per user, each in its own directory so that deleting it takes SQLite's side files with it.
struct UserStores {
    var directory = URL.applicationSupportDirectory.appending(path: "users")

    static let schema = Schema([
        Article.self, NewsletterSubscription.self, NewsletterRequest.self, RssSubscription.self, Mail.self,
        CatalogNewsletter.self, CatalogFeed.self, User.self, SignInMethod.self, PersonalAddress.self,
        SyncRecord.self,
    ])

    func container(for user: UUID) throws -> ModelContainer {
        let home = home(of: user)
        try FileManager.default.createDirectory(at: home, withIntermediateDirectories: true)
        return try ModelContainer(
            for: Self.schema,
            configurations: ModelConfiguration(schema: Self.schema, url: home.appending(path: "store.sqlite")))
    }

    /// Removes the user's snapshot. Let go of their container, and stop their `SyncCoordinator`, first.
    func delete(_ user: UUID) throws {
        let home = home(of: user)
        if FileManager.default.fileExists(atPath: home.path) {
            try FileManager.default.removeItem(at: home)
        }
    }

    /// Removes every user's snapshot but `user`'s: on sign-out, account switch and withdrawal. Let go of their
    /// containers, and stop their `SyncCoordinator`s, first.
    func deleteAll(except user: UUID? = nil) throws {
        guard FileManager.default.fileExists(atPath: directory.path) else { return }
        for name in try FileManager.default.contentsOfDirectory(atPath: directory.path) where name != user?.uuidString {
            try FileManager.default.removeItem(at: directory.appending(path: name))
        }
    }

    /// For tests and previews.
    static func inMemory() throws -> ModelContainer {
        try ModelContainer(for: schema, configurations: ModelConfiguration(isStoredInMemoryOnly: true))
    }

    private func home(of user: UUID) -> URL {
        directory.appending(path: user.uuidString)
    }
}
