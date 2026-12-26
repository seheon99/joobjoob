import Foundation

/// An Article in the Feed: still Received.
struct FeedArticle: Identifiable, Equatable, Sendable {
    let id: UUID
    let title: String
    let summary: String?
    let url: String
    let imageURL: String?
    let publishedAt: Date?
    let isAd: Bool
    let sourceKind: SourceKind
    let sourceTitle: String?
    let feedID: UUID?
}
