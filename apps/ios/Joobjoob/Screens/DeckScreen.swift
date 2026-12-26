import SwiftData
import SwiftUI

/// 피드: the Feed as a stack of cards, decided by swiping or with the buttons.
struct DeckScreen: View {
    let user: UserSession

    @Query private var subscriptions: [RssSubscription]
    @Query private var records: [SyncRecord]
    @State private var page: OpenedPage?
    @State private var toast: Int?

    private var session: FeedSession { user.feed }
    private var sync: SyncCoordinator { user.sync }

    var body: some View {
        NavigationStack {
            content
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(Color.canvas)
                .navigationTitle("피드")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    if let count = session.articles?.count, count > 0 {
                        ToolbarItem(placement: .topBarTrailing) {
                            Text("\(count)개")
                                .textStyle(.uiSmall)
                                .foregroundStyle(Color.inkMuted)
                                .fixedSize()
                        }
                    }
                }
        }
        .overlay(alignment: .bottom) {
            if toast != nil {
                Toast(message: String(localized: "저장하지 못해 되돌렸어요."))
            }
        }
        .onChange(of: session.saveFailures) {
            toast = session.saveFailures
            AccessibilityNotification.Announcement(String(localized: "저장하지 못해 되돌렸어요.")).post()
        }
        .task(id: toast) {
            guard toast != nil, (try? await Task.sleep(for: .seconds(3))) != nil else { return }
            toast = nil
        }
        .safariSheet($page)
    }

    @ViewBuilder private var content: some View {
        switch sync.status(of: .feed, hasSnapshot: session.articles != nil) {
        case .loading:
            LoadingView(label: "새 소식을 불러오는 중이에요.")
        case .failed(let failure):
            FailureView(failure: failure, sync: sync, dataset: .feed)
        case .ready(let failure):
            let articles = session.articles ?? []
            VStack(spacing: Spacing.space(3)) {
                if let failure {
                    FailureBanner(failure: failure, sync: sync, dataset: .feed)
                }
                if articles.isEmpty {
                    empty
                } else {
                    cards(articles)
                }
                actions(first: articles.first)
            }
            .padding(.bottom, Spacing.space(3))
        }
    }

    private func cards(_ articles: [FeedArticle]) -> some View {
        ZStack {
            // The next card peeks out below the current one.
            ForEach(Array(articles.prefix(2).enumerated().reversed()), id: \.element.id) { index, article in
                DeckCard(article: article, canDecide: session.canDecide && index == 0) { decision in
                    decide(decision, article)
                } open: {
                    page = OpenedPage(article.url)
                }
                .scaleEffect(index == 0 ? 1 : 0.96)
                .offset(y: index == 0 ? 0 : 12)
                .allowsHitTesting(index == 0)
                .accessibilityHidden(index > 0)
            }
        }
        .padding(.horizontal, Spacing.gutter)
        .padding(.top, Spacing.space(2))
        .padding(.bottom, Spacing.space(3))
    }

    private var empty: some View {
        let state = EmptyDeck(
            rssSubscriptions: subscriptions.count,
            hasSubscriptionSnapshot: records.contains { $0.dataset == SyncDataset.subscriptions.rawValue })
        return VStack(spacing: Spacing.space(5)) {
            if state == .caughtUp {
                Image(systemName: "checkmark")
                    .font(.system(size: 80, weight: .light))
                    .foregroundStyle(Color.inkMuted)
                    .accessibilityHidden(true)
            }
            Text(message(state))
                .textStyle(.uiHeading)
                .foregroundStyle(Color.ink)
            if state == .noSubscription {
                Text("구독 탭에서 피드를 추가할 수 있어요.")
                    .textStyle(.uiSmall)
                    .foregroundStyle(Color.inkMuted)
            }
        }
        .multilineTextAlignment(.center)
        .padding(Spacing.gutter)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private func message(_ state: EmptyDeck) -> LocalizedStringKey {
        switch state {
        case .caughtUp: "모든 소식을 살펴봤어요."
        case .noSubscription: "구독 설정에서 첫 피드를 등록해 주세요."
        case .unknown: "새 소식이 없어요."
        }
    }

    @ViewBuilder private func actions(first: FeedArticle?) -> some View {
        if first != nil || session.canUndo {
            HStack(alignment: .top, spacing: Spacing.space(6)) {
                if let first {
                    DecisionButton(label: "버리기", symbol: "trash") { decide(.discard, first) }
                        .disabled(!session.canDecide)
                }
                DecisionButton(label: "되돌리기", symbol: "arrow.uturn.backward") {
                    if session.undo() {
                        AccessibilityNotification.Announcement(String(localized: "직전 선택을 되돌렸어요.")).post()
                    }
                }
                .disabled(!session.canUndo)
                .accessibilityLabel("직전 선택 되돌리기")
                if let first {
                    DecisionButton(label: "챙기기", symbol: "archivebox") { decide(.pick, first) }
                        .disabled(!session.canDecide)
                }
            }
        }
    }

    private func decide(_ decision: Decision, _ article: FeedArticle) {
        guard session.decide(decision, about: article.id) else { return }
        let done = decision == .pick ? String(localized: "챙겼어요.") : String(localized: "버렸어요.")
        AccessibilityNotification.Announcement("\(done) \(article.title)").post()
    }
}

private struct DecisionButton: View {
    let label: LocalizedStringKey
    let symbol: String
    let action: () -> Void

    @Environment(\.isEnabled) private var isEnabled

    var body: some View {
        Button(action: action) {
            VStack(spacing: Spacing.space(1)) {
                Image(systemName: symbol)
                    .font(.system(size: IconSize.large))
                    .frame(width: Spacing.decision, height: Spacing.decision)
                    .background(Color.fill, in: Circle())
                Text(label)
                    .textStyle(.uiSmall)
            }
            .foregroundStyle(Color.inkSecondary)
            .opacity(isEnabled ? 1 : 0.5)
        }
        .buttonStyle(.plain)
    }
}

/// One article. A horizontal drag past the trigger decides it; a tap opens the original.
private struct DeckCard: View {
    let article: FeedArticle
    let canDecide: Bool
    let decide: (Decision) -> Void
    let open: () -> Void

    @State private var offset = CGSize.zero
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var armed: Decision? { swipeDecision(offset) }

    var body: some View {
        VStack(alignment: .leading, spacing: Spacing.space(4)) {
            if let image = article.imageURL.flatMap(webURL) {
                Color.fill
                    .frame(height: 160)
                    .overlay {
                        AsyncImage(url: image) { $0.resizable().scaledToFill() } placeholder: { Color.fill }
                    }
                    .clipShape(RoundedRectangle(cornerRadius: Radius.small))
                    .accessibilityHidden(true)
            }
            Text(verbatim: article.title)
                .textStyle(.contentTitle)
                .foregroundStyle(Color.ink)
                .layoutPriority(1)
            Text(verbatim: article.summary ?? "")
                .textStyle(.contentBody)
                .foregroundStyle(Color.inkSecondary)
                .frame(maxHeight: .infinity, alignment: .top)
                .clipped()
            footer
        }
        .padding(Spacing.space(6))
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(Color.surface, in: RoundedRectangle(cornerRadius: Radius.large))
        .overlay(RoundedRectangle(cornerRadius: Radius.large).stroke(Color.hairline))
        .overlay { stamp }
        .contentShape(RoundedRectangle(cornerRadius: Radius.large))
        .offset(offset)
        .rotationEffect(.degrees(offset.width / 20))
        .onTapGesture(perform: open)
        .gesture(drag)
        .sensoryFeedback(.impact, trigger: armed) { _, new in new != nil }
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isLink)
        .accessibilityAction(.default, open)
        .accessibilityAction(named: "챙기기") { decide(.pick) }
        .accessibilityAction(named: "버리기") { decide(.discard) }
    }

    private var footer: some View {
        HStack(spacing: Spacing.space(2)) {
            if article.isAd {
                Text("광고")
                    .textStyle(.uiSmall)
                    .padding(.horizontal, Spacing.space(2))
                    .background(Color.fill, in: RoundedRectangle(cornerRadius: Radius.extraSmall))
            }
            Text(verbatim: article.sourceTitle ?? "")
                .textStyle(.uiSmall)
                .lineLimit(1)
                .frame(maxWidth: .infinity, alignment: .leading)
            Text(
                article.publishedAt?.formatted(
                    Date.FormatStyle(date: .numeric, time: .omitted, locale: Locale(identifier: "ko_KR")))
                    ?? String(localized: "날짜 정보 없음")
            )
            .textStyle(.uiSmall)
        }
        .foregroundStyle(Color.inkMuted)
    }

    @ViewBuilder private var stamp: some View {
        if canDecide, abs(offset.width) > abs(offset.height) {
            let picks = offset.width > 0
            let color = picks ? Color.swipePick : Color.swipeDiscard
            let reveal = min(abs(offset.width) / swipeTrigger, 1)
            Label(picks ? "챙기기" : "버리기", systemImage: picks ? "archivebox" : "trash")
                .textStyle(.uiTitle)
                .foregroundStyle(color)
                .padding(Spacing.space(3))
                .overlay(RoundedRectangle(cornerRadius: Radius.extraSmall).stroke(color, lineWidth: 3))
                .rotationEffect(.degrees(picks ? -12 : 12))
                .opacity(reveal)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(color.opacity(0.12 * reveal), in: RoundedRectangle(cornerRadius: Radius.large))
                .accessibilityHidden(true)
        }
    }

    private var drag: some Gesture {
        DragGesture(minimumDistance: 10)
            .onChanged { value in
                if canDecide { offset = value.translation }
            }
            .onEnded { value in
                guard canDecide, let decision = swipeDecision(value.translation) else {
                    withAnimation(reduceMotion ? nil : .spring) { offset = .zero }
                    return
                }
                withAnimation(reduceMotion ? nil : .easeIn(duration: 0.2)) {
                    offset.width = decision == .pick ? 800 : -800
                } completion: {
                    decide(decision)
                    // Still here: it wasn't taken.
                    offset = .zero
                }
            }
    }
}
