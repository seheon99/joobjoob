import SwiftData
import SwiftUI
import UIKit

/// 보관함: the decided articles by the day they were decided. A newsletter's letter is kept for reading offline.
struct LibraryScreen: View {
    let user: UserSession

    private enum Shelf: CaseIterable {
        case picked, discarded
    }

    @Query(sort: \Article.decidedAt, order: .reverse) private var articles: [Article]
    @State private var shelf = Shelf.picked
    @Environment(\.openURL) private var openURL
    @State private var undoMessage = false
    @State private var lastHapticCount = 0
    @State private var failureToast: Int?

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
            .onAppear { Task { await user.library.refresh() } }
            .onChange(of: user.library.acceptedDiscards) { _, count in
                guard count > lastHapticCount else { return }
                lastHapticCount = count
                UIImpactFeedbackGenerator(style: .light).impactOccurred()
            }
            .onChange(of: user.library.successfulDiscards) { _, _ in
                undoMessage = true
                Task {
                    try? await Task.sleep(for: .seconds(4))
                    undoMessage = false
                }
            }
            .overlay(alignment: .bottom) {
                if failureToast != nil {
                    Toast(message: String(localized: "저장하지 못해 되돌렸어요."))
                        .padding(.bottom, undoMessage && user.library.canUndo ? 64 : 0)
                }
            }
            .onChange(of: user.library.saveFailures) { _, count in
                failureToast = count
                AccessibilityNotification.Announcement(String(localized: "저장하지 못해 되돌렸어요.")).post()
            }
            .task(id: failureToast) {
                guard failureToast != nil, (try? await Task.sleep(for: .seconds(3))) != nil else { return }
                failureToast = nil
            }
            .overlay(alignment: .bottom) {
                if undoMessage && user.library.canUndo {
                    HStack {
                        Text("버렸어요.")
                        Spacer()
                        Button("실행 취소") {
                            if user.library.undo() { undoMessage = false }
                        }
                        .accessibilityLabel("버린 글 실행 취소")
                    }
                    .padding(Spacing.gutter)
                    .background(Color.ink, in: Capsule())
                    .foregroundStyle(Color.surface)
                    .padding(Spacing.gutter)
                }
            }
            .navigationDestination(for: PersistentIdentifier.self) { id in
                if let article = articles.first(where: { $0.persistentModelID == id }) {
                    LetterScreen(article: article)
                }
            }
        }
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
        let content = SourceRow(
            name: article.title, detail: article.sourceTitle ?? "",
            image: SourceImage(url: article.sourceImageURL))
        if article.letterHTML != nil || article.letterText != nil {
            NavigationLink(value: article.persistentModelID) { content }
                .swipeActions(edge: .leading, allowsFullSwipe: true) {
                    if shelf == .picked {
                        Button("버리기", systemImage: "trash") { discard(article) }
                            .tint(.red)
                            .accessibilityLabel("\(article.title) 버리기")
                    }
                }
        } else {
            Button {
                if let url = webURL(article.url) { openURL(url) }
            } label: {
                content
            }
            .swipeActions(edge: .leading, allowsFullSwipe: true) {
                if shelf == .picked {
                    Button("버리기", systemImage: "trash") { discard(article) }
                        .tint(.red)
                        .accessibilityLabel("\(article.title) 버리기")
                }
            }
        }
    }

    private func discard(_ article: Article) {
        _ = user.library.discard(article.id)
    }
}

/// The letter a newsletter article came from, as stored.
private struct LetterScreen: View {
    let article: Article

    @Environment(\.openURL) private var openURL

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            VStack(alignment: .leading, spacing: Spacing.space(1)) {
                Text(verbatim: article.title)
                    .textStyle(.uiHeading)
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
            if let original = webURL(article.url) {
                Button("원문 열기") { openURL(original) }
            }
        }
    }
}
