import Foundation
import Observation
import SwiftData

/// Actions made from the Library. The latest successful discard can be restored once.
@MainActor
@Observable
final class LibrarySession {
    private(set) var saveFailures = 0
    private(set) var acceptedDiscards = 0
    private(set) var successfulDiscards = 0

    private struct Discard {
        let article: Article
    }

    @ObservationIgnored private let sync: SyncCoordinator
    @ObservationIgnored private var latestDiscard: Discard?
    @ObservationIgnored private var writes: [UUID: Task<Void, Never>] = [:]
    @ObservationIgnored private var numbers: [UUID: Int] = [:]
    @ObservationIgnored private var previousUndo: [UUID: Discard] = [:]

    init(sync: SyncCoordinator) { self.sync = sync }

    var canDiscard: Bool { sync.outage == nil }
    var canUndo: Bool { canDiscard && latestDiscard != nil }

    func refresh() async { await sync.refresh(.library) }

    @discardableResult
    func discard(_ id: UUID) -> Bool {
        guard canDiscard,
            let article = try? sync.store.mainContext.fetch(
                FetchDescriptor<Article>(predicate: #Predicate { $0.id == id && !$0.isDiscarded })
            ).first
        else { return false }
        if let latestDiscard { previousUndo[id] = latestDiscard }
        latestDiscard = Discard(article: article)
        article.isDiscarded = true
        write(article, discarded: true)
        acceptedDiscards += 1
        return true
    }

    @discardableResult
    func undo() -> Bool {
        guard canUndo, let discard = latestDiscard else { return false }
        latestDiscard = nil
        discard.article.isDiscarded = false
        write(discard.article, discarded: false)
        return true
    }

    func settled() async {
        for write in writes.values { await write.value }
    }

    private func write(_ article: Article, discarded: Bool) {
        let id = article.id
        let previous = writes[id]
        let number = numbers[id, default: 0] + 1
        numbers[id] = number
        let snapshot = FeedArticle(
            id: id, title: article.title, summary: article.summary, url: article.url, imageURL: article.imageURL,
            publishedAt: article.publishedAt, isAd: article.isAd, sourceKind: article.sourceKind,
            sourceTitle: article.sourceTitle, feedID: article.feedID)
        writes[id] = Task {
            await previous?.value
            do {
                let result = try await sync.client.articleStateWrite(
                    path: .init(id: id.uuidString), body: .json(.init(state: discarded ? .discarded : .picked))
                ).ok.body.json
                try? sync.update(.library) { context in
                    guard let stored = try context.fetch(FetchDescriptor<Article>(predicate: #Predicate { $0.id == id })).first
                    else { return }
                    stored.isDiscarded = discarded
                    stored.decidedAt = result.changedAt
                }
                if discarded {
                    successfulDiscards += 1
                    previousUndo[id] = nil
                }
            } catch {
                saveFailures += 1
                guard numbers[id] == number else { return }
                try? sync.update(.library) { context in
                    let stored = try context.fetch(FetchDescriptor<Article>(predicate: #Predicate { $0.id == id })).first
                    stored?.isDiscarded = !discarded
                    if discarded {
                        if self.latestDiscard?.article.id == id {
                            self.latestDiscard = self.previousUndo.removeValue(forKey: id)
                        }
                    } else {
                        self.latestDiscard = Discard(article: stored ?? snapshot.asArticle(discardedAt: .now))
                    }
                }
            }
        }
    }
}

private extension FeedArticle {
    func asArticle(discardedAt: Date) -> Article {
        Article(
            id: id, title: title, summary: summary, url: url, imageURL: imageURL, publishedAt: publishedAt,
            isAd: isAd, sourceKind: sourceKind, sourceTitle: sourceTitle, feedID: feedID,
            isDiscarded: true, decidedAt: discardedAt)
    }
}
