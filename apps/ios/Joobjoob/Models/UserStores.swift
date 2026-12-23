import Foundation
import SwiftData

/// One store file per user, each in its own directory so that deleting it takes SQLite's side files with it.
struct UserStores {
    var directory = URL.applicationSupportDirectory.appending(path: "users")

    static let schema = Schema([
        Article.self, NewsletterSubscription.self, NewsletterRequest.self, RssSubscription.self, Mail.self,
        CatalogNewsletter.self, CatalogFeed.self, User.self, PersonalAddress.self, SyncRecord.self,
    ])

    func container(for user: UUID) throws -> ModelContainer {
        let home = home(of: user)
        try FileManager.default.createDirectory(at: home, withIntermediateDirectories: true)
        return try ModelContainer(
            for: Self.schema,
            configurations: ModelConfiguration(schema: Self.schema, url: home.appending(path: "store.sqlite")))
    }

    /// Removes the user's snapshot: on sign-out, account switch and withdrawal. Let go of their container, and stop
    /// their `SyncCoordinator`, first.
    func delete(_ user: UUID) throws {
        let home = home(of: user)
        if FileManager.default.fileExists(atPath: home.path) {
            try FileManager.default.removeItem(at: home)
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
