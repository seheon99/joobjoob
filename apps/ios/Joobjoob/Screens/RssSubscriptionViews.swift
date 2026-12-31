import SwiftData
import SwiftUI
import UIKit

/// The feed just unsubscribed from, which the notice offers to subscribe to again.
struct RemovedFeed: Equatable {
    var url: String
    var title: String
}

struct UnsubscribeButton: View {
    let sync: SyncCoordinator
    let id: UUID
    let url: String
    let title: String
    @Binding var removed: RemovedFeed?
    @Binding var failure: String?

    @State private var request = UserRequest()

    var body: some View {
        Button("구독 해지") {
            request.run {
                try await sync.unsubscribeFeed(id)
                removed = RemovedFeed(url: url, title: title)
            } report: {
                failure = $0
            }
        }
        .buttonStyle(RowButtonStyle())
        .disabled(request.isBusy || sync.outage != nil)
        .accessibilityLabel("\(title) 구독 해지")
    }
}

/// An RSS subscription row whose leading swipe runs the same unsubscribe operation as the Catalog button.
struct SubscriptionFeedRow: View {
    let sync: SyncCoordinator
    let id: UUID
    let url: String
    let title: String
    let image: SourceImage
    @Binding var removed: RemovedFeed?
    @Binding var failure: String?

    @State private var request = UserRequest()

    var body: some View {
        SourceRow(name: title, detail: urlHost(url), image: image)
            .swipeActions(edge: .trailing, allowsFullSwipe: true) {
                Button("구독 해지", systemImage: "trash", action: unsubscribe)
                    .tint(.red)
                    .disabled(request.isBusy || sync.outage != nil)
                    .accessibilityLabel("\(title) 구독 해지")
            }
    }

    private func unsubscribe() {
        request.run {
            try await sync.unsubscribeFeed(id)
            removed = RemovedFeed(url: url, title: title)
            UIImpactFeedbackGenerator(style: .light).impactOccurred()
        } report: {
            failure = $0
        }
    }
}

extension View {
    /// "{feed} 구독을 해지했어요" for a few seconds, with 되돌리기: it subscribes again without importing past
    /// articles; the ones already received never left.
    func unsubscribeNotice(_ removed: Binding<RemovedFeed?>, sync: SyncCoordinator, failure: Binding<String?>)
        -> some View
    {
        overlay(alignment: .bottom) {
            if let feed = removed.wrappedValue {
                Toast(message: String(localized: "\(feed.title) 구독을 해지했어요"), actionTitle: "되돌리기") {
                    removed.wrappedValue = nil
                    Task {
                        do {
                            try await sync.subscribeFeed(url: feed.url, importCount: 0)
                        } catch {
                            failure.wrappedValue = String(localized: "다시 구독하지 못했어요.")
                        }
                    }
                }
            }
        }
        .task(id: removed.wrappedValue) {
            guard removed.wrappedValue != nil, (try? await Task.sleep(for: .seconds(5))) != nil else { return }
            removed.wrappedValue = nil
        }
    }
}

/// A row's own action. It doesn't make the whole row a button.
struct RowButtonStyle: ButtonStyle {
    var isPrimary = false

    @Environment(\.isEnabled) private var isEnabled

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .textStyle(.uiSmall)
            .fontWeight(.medium)
            .foregroundStyle(isPrimary ? Color.onPrimary : Color.inkSecondary)
            .padding(.horizontal, Spacing.space(3))
            .frame(minHeight: Spacing.controlCompact)
            .background(isPrimary ? Color.primaryBrand : Color.fill, in: Capsule())
            .opacity(isEnabled ? (configuration.isPressed ? 0.8 : 1) : 0.5)
    }
}

/// Checks a feed by its address, then subscribes to it with as many past articles as the user picks.
struct FeedImportSheet: View {
    let sync: SyncCoordinator
    /// Given by the Catalog; nil asks for the address first.
    var address: String?

    @Environment(\.dismiss) private var dismiss
    /// For the feed's image.
    @Query private var catalogFeeds: [CatalogFeed]
    @State private var url = ""
    @State private var preview: FeedPreview?
    @State private var count = 0.0
    @State private var imported: Int?
    @State private var request = UserRequest()

    private var isDisabled: Bool { request.isBusy || sync.outage != nil }

    var body: some View {
        NavigationStack {
            Group {
                if let imported {
                    done(imported)
                } else if let preview {
                    importForm(preview)
                } else if address == nil {
                    addressForm
                } else {
                    VStack(spacing: Spacing.space(3)) {
                        if let failure = request.failure {
                            Text(failure).textStyle(.uiBody).foregroundStyle(Color.negative)
                        } else {
                            LoadingView(label: "피드를 확인하고 있어요.")
                        }
                    }
                }
            }
            .navigationTitle(preview == nil ? "직접 가져오기" : "피드 구독")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("닫기") { dismiss() }
                }
            }
        }
        .task {
            if let address { request.run { try await check(address) } }
        }
    }

    private var addressForm: some View {
        Form {
            Section {
                TextField("https://example.com/feed.xml", text: $url)
                    .textContentType(.URL)
                    .keyboardType(.URL)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .submitLabel(.done)
                    .onSubmit(add)
                    .accessibilityLabel("피드 주소")
            } header: {
                Text("RSS나 Atom 피드 주소를 붙여 넣어 주세요.")
            } footer: {
                status
            }
            Button("추가", action: add)
                .disabled(isDisabled || url.trimmingCharacters(in: .whitespaces).isEmpty)
        }
    }

    private func importForm(_ preview: FeedPreview) -> some View {
        let available = preview.availableArticleCount
        let picked = Int(count)
        return Form {
            Section {
                SourceRow(
                    name: preview.title, detail: "RSS · \(urlHost(preview.url))",
                    image: SourceImage(url: catalogFeeds.imageURL(ofFeed: preview.url)))
            }
            Section("가져올 이전 소식") {
                VStack(spacing: Spacing.space(2)) {
                    Text("\(picked)개")
                        .font(.custom(TextStyle.uiTitle.fontName, size: 48, relativeTo: .largeTitle))
                        .monospacedDigit()
                        .foregroundStyle(Color.primaryBrand)
                    Text(
                        picked == 0
                            ? "지금부터 올라오는 새 소식만 받아요"
                            : picked == available ? "가져올 수 있는 모든 소식" : "가장 최근에 올라온 소식부터 받아요"
                    )
                    .textStyle(.uiBody)
                    if available > 0 {
                        Slider(value: $count, in: 0...Double(available), step: 1) {
                            Text("가져올 이전 소식")
                        }
                        .accessibilityValue("소식 \(picked)개")
                    }
                }
                .frame(maxWidth: .infinity)
                .multilineTextAlignment(.center)
            }
            Section {
                Button(picked > 0 ? "\(picked)개 받고 구독하기" : "구독하기") {
                    subscribe(preview, picked)
                }
                .disabled(isDisabled || preview.isSubscribed)
            } footer: {
                status
            }
        }
    }

    private func done(_ imported: Int) -> some View {
        ContentUnavailableView {
            Label {
                Text(imported > 0 ? "\(imported)개의 소식이 추가되었어요!" : "구독을 시작했어요!")
                    .textStyle(.uiHeading)
            } icon: {
                Image(systemName: "checkmark.circle")
            }
        } description: {
            // The Feed is fetched once in a process, so what was imported shows from the next one.
            Text(imported > 0 ? "앱을 다시 실행하면 피드에서 볼 수 있어요." : "새 소식이 올라오면 피드에 쌓여요.")
                .textStyle(.uiBody)
        } actions: {
            Button("확인") { dismiss() }
                .buttonStyle(.borderedProminent)
        }
    }

    @ViewBuilder private var status: some View {
        if let failure = request.failure {
            Text(failure).foregroundStyle(Color.negative)
        } else if sync.outage != nil {
            Text("지금은 서버에 연결할 수 없어 바꿀 수 없어요.")
        }
    }

    private func add() {
        let address = url.trimmingCharacters(in: .whitespaces)
        guard !address.isEmpty, !isDisabled else { return }
        request.run { try await check(address) }
    }

    private func check(_ address: String) async throws {
        let checked = try await sync.previewFeed(url: address)
        preview = checked
        if checked.isSubscribed { throw ActionFailure(message: String(localized: "이미 구독 중인 RSS예요.")) }
    }

    private func subscribe(_ preview: FeedPreview, _ picked: Int) {
        request.run {
            do {
                try await sync.subscribeFeed(url: preview.url, importCount: picked)
                imported = picked
            } catch let error as ActionFailure where error.status == 409 {
                // The feed changed since it was checked: check it again, and say why.
                count = 0
                try await check(preview.url)
                throw error
            }
        }
    }
}

func urlHost(_ url: String) -> String {
    URL(string: url)?.host() ?? url
}
