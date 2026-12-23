import Foundation
import Observation
import SwiftData

enum Decision {
    case pick, discard
}

/// The Feed on screen and the user's Decisions about it (ADR 0002). Make one for each `SyncCoordinator`: it has the
/// Feed fetched once, and keeps what was done since for as long as it lives.
@MainActor
@Observable
final class FeedSession {
    /// A Pick or Discard that can be undone; it also marks its article as decided.
    private struct Step: Equatable {
        let id = UUID()
        let article: FeedArticle
        let decision: Decision
    }

    /// The server's Feed, never changed after it arrives: it isn't fetched again.
    private var fetched: [FeedArticle]?
    private var decided: [UUID: Step] = [:]
    /// Undo history, the latest step last.
    private var history: [Step] = []
    /// Counts the writes that failed and were taken back, for the screen to tell the user about each.
    private(set) var saveFailures = 0

    @ObservationIgnored private let sync: SyncCoordinator
    /// Each article's latest write, which its next one waits for.
    @ObservationIgnored private var writes: [UUID: Task<Void, Never>] = [:]
    /// Counts each article's writes, to tell whether one is still the latest.
    @ObservationIgnored private var writeCounts: [UUID: Int] = [:]
    /// The Decision the server holds about each article; none while it is Received.
    @ObservationIgnored private var held: [UUID: Step] = [:]
    @ObservationIgnored private var letterReads: [Task<Void, Never>] = []

    init(sync: SyncCoordinator) {
        self.sync = sync
        let client = sync.client
        sync.register(.feed) { [weak self] in
            let articles = try await client.feedFeed().ok.body.json.articles.map(FeedArticle.init)
            return { _ in self?.fetched = articles }
        }
    }

    /// The articles to show, the next one first; nil until the Feed has been fetched (`sync` says why, under `.feed`).
    var articles: [FeedArticle]? {
        guard let undecided = fetched?.filter({ decided[$0.id] == nil }) else { return nil }
        guard let subscribed = subscribedFeeds else { return undecided }
        return undecided.filter { article in article.feedID.map(subscribed.contains) ?? true }
    }

    /// False during an outage: nothing can be written.
    var canDecide: Bool { sync.outage == nil }

    var canUndo: Bool { canDecide && !history.isEmpty }

    /// The RSS subscriptions as stored; nil until they have synced, as an older snapshot could hide a new one's.
    private var subscribedFeeds: Set<UUID>? {
        guard sync.hasSynced(.subscriptions) else { return nil }
        _ = sync.revision
        let stored = try? sync.store.mainContext.fetch(FetchDescriptor<RssSubscription>())
        return stored.map { Set($0.map(\.id)) }
    }

    /// Picks or discards the first article of the Feed: it leaves now, and comes back only if the write fails. False
    /// when `id` isn't the first article, or during an outage.
    @discardableResult
    func decide(_ decision: Decision, about id: UUID) -> Bool {
        guard canDecide, let article = articles?.first, article.id == id else { return false }
        let step = Step(article: article, decision: decision)
        decided[id] = step
        history.append(step)
        write(step, about: article)
        return true
    }

    /// Takes back the latest Pick or Discard: its article returns to its place, and is written back to Received.
    /// False when there is none, or during an outage.
    @discardableResult
    func undo() -> Bool {
        guard canUndo, let step = history.popLast() else { return false }
        decided[step.article.id] = nil
        write(nil, about: step.article)
        return true
    }

    /// Returns once no write, nor the letter read that follows one, is under way.
    func settled() async {
        for write in writes.values {
            await write.value
        }
        for read in letterReads {
            await read.value
        }
    }

    /// Writes a Decision, or for nil an Undo, once the article's previous write has been answered. Nothing is sent
    /// when the server already holds that state, as after a failed Pick that was undone. A Decision made over one
    /// the server still holds, because its Undo failed, is taken back rather than sent.
    private func write(_ step: Step?, about article: FeedArticle) {
        let id = article.id
        let previous = writes[id]
        let number = writeCounts[id, default: 0] + 1
        writeCounts[id] = number
        writes[id] = Task {
            await previous?.value
            let holds = held[id]
            if step?.decision == holds?.decision {
                held[id] = step
            } else if step != nil, holds != nil {
                takeBack(step, number, about: id)
            } else {
                await send(step, number, about: article)
            }
        }
    }

    private func send(_ step: Step?, _ number: Int, about article: FeedArticle) async {
        let state: Components.Schemas.StateWrite.StatePayload =
            switch step?.decision {
            case .pick: .picked
            case .discard: .discarded
            case nil: .received
            }
        do {
            let written = try await sync.client.articleStateWrite(
                path: .init(id: article.id.uuidString), body: .json(.init(state: state))
            ).ok.body.json
            held[article.id] = step
            store(article, state, changedAt: written.changedAt)
            if state != .received, article.sourceKind == .newsletter {
                // Beside the write chain, so that an Undo doesn't wait for it.
                letterReads.append(Task { await readLetter(of: article.id) })
            }
        } catch {
            saveFailures += 1
            takeBack(step, number, about: article.id)
        }
    }

    /// Puts the screen back to what the server holds, unless the user has done something else with the article
    /// since: then the write for that settles it.
    private func takeBack(_ step: Step?, _ number: Int, about id: UUID) {
        if let step { history.removeAll { $0 == step } }
        guard writeCounts[id] == number else { return }
        decided[id] = held[id]
        if let holds = held[id], !history.contains(holds) { history.append(holds) }
    }

    /// Makes the stored Library match what the server has just accepted. A Received article isn't in it.
    /// A store that can't be written is left for the next sync to correct.
    private func store(_ article: FeedArticle, _ state: Components.Schemas.StateWrite.StatePayload, changedAt: Date) {
        try? sync.update(.library) { context in
            let stored = try context.article(article.id)
            guard state != .received else {
                if let stored { context.delete(stored) }
                return
            }
            if let stored {
                stored.isDiscarded = state == .discarded
                stored.decidedAt = changedAt
            } else {
                context.insert(Article(article, isDiscarded: state == .discarded, decidedAt: changedAt))
            }
        }
    }

    /// Keeps the letter of an article in the 보관함 for reading offline. When this fails, the next process's
    /// Library sync gets it.
    private func readLetter(of id: UUID) async {
        guard let letter = try? await sync.client.letterRead(path: .init(id: id.uuidString)).ok.body.json else { return }
        try? sync.update(.library) { context in
            let stored = try context.article(id)
            stored?.letterHTML = letter.html
            stored?.letterText = letter.text
        }
    }
}

extension ModelContext {
    fileprivate func article(_ id: UUID) throws -> Article? {
        try fetch(FetchDescriptor<Article>(predicate: #Predicate { $0.id == id })).first
    }
}

extension Article {
    fileprivate convenience init(_ article: FeedArticle, isDiscarded: Bool, decidedAt: Date) {
        self.init(
            id: article.id, title: article.title, summary: article.summary, url: article.url,
            imageURL: article.imageURL, publishedAt: article.publishedAt, isAd: article.isAd,
            sourceKind: article.sourceKind, sourceTitle: article.sourceTitle, feedID: article.feedID,
            isDiscarded: isDiscarded, decidedAt: decidedAt)
    }
}

extension FeedArticle {
    fileprivate init(_ article: Components.Schemas.FeedArticle) throws {
        guard let id = UUID(uuidString: article.id) else { throw UnreadableFeed() }
        self.init(
            id: id, title: article.title, summary: article.summary, url: article.url, imageURL: article.imageUrl,
            publishedAt: article.publishedAt, isAd: article.ad, sourceKind: SourceKind(server: article.source.kind),
            sourceTitle: article.source.title, feedID: article.source.feedId.flatMap(UUID.init(uuidString:)))
    }
}

private struct UnreadableFeed: Error {}
