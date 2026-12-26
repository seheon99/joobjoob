import SwiftData
import SwiftUI

/// A screen over one stored dataset: its snapshot under the last-updated banner, or why there is none.
struct DatasetView<Content: View>: View {
    let sync: SyncCoordinator
    let dataset: SyncDataset
    private let content: () -> Content

    @Query private var records: [SyncRecord]

    init(sync: SyncCoordinator, dataset: SyncDataset, @ViewBuilder content: @escaping () -> Content) {
        self.sync = sync
        self.dataset = dataset
        self.content = content
        let name = dataset.rawValue
        _records = Query(filter: #Predicate<SyncRecord> { $0.dataset == name })
    }

    var body: some View {
        switch sync.status(of: dataset, hasSnapshot: !records.isEmpty) {
        case .loading:
            LoadingView()
        case .failed(let failure):
            FailureView(failure: failure, sync: sync, dataset: dataset)
        case .ready(let failure):
            VStack(spacing: 0) {
                if let failure {
                    FailureBanner(failure: failure, sync: sync, dataset: dataset)
                }
                if let syncedAt = records.map(\.syncedAt).max() {
                    Text("마지막 업데이트 \(syncedAt.formatted(lastUpdated))")
                        .textStyle(.uiSmall)
                        .foregroundStyle(Color.inkMuted)
                        .frame(maxWidth: .infinity, alignment: .trailing)
                        .padding(.horizontal, Spacing.gutter)
                        .padding(.vertical, Spacing.space(1))
                }
                content()
            }
            .background(Color.canvas)
        }
    }

    private var lastUpdated: Date.FormatStyle {
        Date.FormatStyle(date: .abbreviated, time: .shortened, locale: Locale(identifier: "ko_KR"))
    }
}

struct LoadingView: View {
    var label: LocalizedStringKey = "불러오는 중이에요."

    var body: some View {
        ProgressView { Text(label).textStyle(.uiSmall) }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}

extension SyncFailure {
    fileprivate var title: LocalizedStringKey {
        switch self {
        case .offline: "오프라인이에요"
        case .serverUnreachable: "서버에 연결할 수 없어요"
        case .updateFailed: "불러오지 못했어요"
        }
    }

    fileprivate var symbol: String {
        switch self {
        case .offline: "wifi.slash"
        case .serverUnreachable: "icloud.slash"
        case .updateFailed: "exclamationmark.triangle"
        }
    }

    fileprivate var explanation: LocalizedStringKey {
        switch self {
        case .offline: "인터넷에 다시 연결되면 불러올게요."
        case .serverUnreachable: "잠시 후 앱을 다시 열어 주세요."
        case .updateFailed: "잠시 후 다시 시도해 주세요."
        }
    }

    fileprivate var bannerText: LocalizedStringKey {
        switch self {
        case .offline: "오프라인이에요. 지금은 바꿀 수 없어요."
        case .serverUnreachable: "서버에 연결할 수 없어요. 지금은 바꿀 수 없어요."
        case .updateFailed: "새 내용을 불러오지 못했어요."
        }
    }
}

/// The whole screen, when there is nothing to show but the failure.
struct FailureView: View {
    let failure: SyncFailure
    let sync: SyncCoordinator
    let dataset: SyncDataset

    var body: some View {
        ContentUnavailableView {
            Label(failure.title, systemImage: failure.symbol)
                .textStyle(.uiHeading)
        } description: {
            Text(failure.explanation)
                .textStyle(.uiBody)
        } actions: {
            if failure.offersRetry {
                RetryButton(sync: sync, dataset: dataset)
                    .buttonStyle(.borderedProminent)
            }
        }
        .background(Color.canvas)
    }
}

/// Above a snapshot that can't be updated.
struct FailureBanner: View {
    let failure: SyncFailure
    let sync: SyncCoordinator
    let dataset: SyncDataset

    var body: some View {
        HStack(spacing: Spacing.space(2)) {
            Image(systemName: failure.symbol)
                .accessibilityHidden(true)
            Text(failure.bannerText)
                .textStyle(.uiSmall)
                .frame(maxWidth: .infinity, alignment: .leading)
            if failure.offersRetry {
                RetryButton(sync: sync, dataset: dataset)
                    .textStyle(.uiLabel)
            }
        }
        .foregroundStyle(failure == .updateFailed ? Color.negative : Color.warning)
        .padding(.horizontal, Spacing.space(3))
        .frame(minHeight: Spacing.targetMin)
        .background(Color.fill, in: RoundedRectangle(cornerRadius: Radius.small))
        .padding(.horizontal, Spacing.gutterNarrow)
        .padding(.top, Spacing.space(2))
    }
}

/// The manual retry, held back while a `Retry-After` lasts.
private struct RetryButton: View {
    let sync: SyncCoordinator
    let dataset: SyncDataset

    var body: some View {
        TimelineView(.periodic(from: .now, by: 1)) { timeline in
            let isBlocked = sync.blockedUntil.map { $0 > timeline.date } ?? false
            Button("다시 시도") { sync.retry(dataset) }
                .disabled(isBlocked || sync.isSyncing(dataset))
                .frame(minHeight: Spacing.targetMin)
        }
    }
}
