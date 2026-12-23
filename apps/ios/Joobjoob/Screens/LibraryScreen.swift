import SwiftData
import SwiftUI

/// 보관함: the decided articles by the day they were decided. A newsletter's letter is kept for reading offline.
struct LibraryScreen: View {
    let user: UserSession

    private enum Shelf: CaseIterable {
        case picked, discarded
    }

    @Query(sort: \Article.decidedAt, order: .reverse) private var articles: [Article]
    @State private var shelf = Shelf.picked
    @State private var page: OpenedPage?

    var body: some View {
        NavigationStack {
            DatasetView(sync: user.sync, dataset: .library) {
                let shown = articles.filter { $0.isDiscarded == (shelf == .discarded) }
                Picker("보관함 필터", selection: $shelf) {
                    ForEach(Shelf.allCases, id: \.self) { shelf in
                        Text(title(shelf)).tag(shelf)
                    }
                }
                .pickerStyle(.segmented)
                .padding(.horizontal, Spacing.gutter)
                .padding(.vertical, Spacing.space(2))
                if shown.isEmpty {
                    Text(shelf == .picked ? "챙긴 글이 없어요." : "버린 글이 없어요.")
                        .textStyle(.uiBody)
                        .foregroundStyle(Color.inkMuted)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                } else {
                    list(shown)
                }
            }
            .navigationTitle("보관함")
            .navigationDestination(for: PersistentIdentifier.self) { id in
                if let article = articles.first(where: { $0.persistentModelID == id }) {
                    LetterScreen(article: article)
                }
            }
        }
        .safariSheet($page)
    }

    private func title(_ shelf: Shelf) -> String {
        let count = articles.count { $0.isDiscarded == (shelf == .discarded) }
        return shelf == .picked ? String(localized: "챙긴 글 \(count)") : String(localized: "버린 글 \(count)")
    }

    private func list(_ shown: [Article]) -> some View {
        List {
            ForEach(libraryDays(shown, decidedAt: \.decidedAt)) { day in
                Section {
                    ForEach(day.items) { article in
                        row(article)
                            .listRowBackground(Color.surface)
                    }
                } header: {
                    Text("\(day.label) \(day.items.count)")
                        .textStyle(.uiSmall)
                }
            }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
    }

    @ViewBuilder private func row(_ article: Article) -> some View {
        let source = article.sourceTitle ?? ""
        let content = SourceRow(
            name: source.isEmpty ? article.title : source, title: article.title, detail: source)
        if article.letterHTML != nil || article.letterText != nil {
            NavigationLink(value: article.persistentModelID) { content }
        } else {
            Button {
                page = OpenedPage(article.url)
            } label: {
                content
            }
        }
    }
}

/// The letter a newsletter article came from, as stored.
private struct LetterScreen: View {
    let article: Article

    @State private var page: OpenedPage?

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            VStack(alignment: .leading, spacing: Spacing.space(1)) {
                Text(verbatim: article.title)
                    .textStyle(.contentTitle)
                    .lineLimit(3)
                Text(verbatim: article.sourceTitle ?? "")
                    .textStyle(.uiSmall)
                    .foregroundStyle(Color.inkMuted)
            }
            .padding(.horizontal, Spacing.gutter)
            .padding(.vertical, Spacing.space(3))
            Divider()
            LetterContent(html: article.letterHTML, text: article.letterText)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(Color.canvas)
        .navigationTitle("레터")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if let original = OpenedPage(article.url) {
                Button("원문 열기") { page = original }
            }
        }
        .safariSheet($page)
    }
}
