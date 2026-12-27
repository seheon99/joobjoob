import SwiftData
import SwiftUI

/// The first launch: a grid of the Catalog's sources to choose from.
struct OnboardingScreen: View {
    let session: AppSession
    let user: UserSession
    let onboarding: Onboarding

    private enum SheetKind: String, Identifiable {
        case signIn, address
        var id: String { rawValue }
    }

    @Query(sort: \CatalogFeed.position) private var feeds: [CatalogFeed]
    @Query(sort: \CatalogNewsletter.position) private var newsletters: [CatalogNewsletter]
    @Query private var users: [User]
    @Query private var addresses: [PersonalAddress]
    @State private var query = ""
    @State private var sheet: SheetKind?
    /// The address sheet was opened to go on subscribing once there is an address.
    @State private var isAwaitingAddress = false
    @State private var request = UserRequest()

    private var sync: SyncCoordinator { user.sync }
    private var isAccountUser: Bool { onboarding.isSignedIn || users.first?.isLinked == true }

    var body: some View {
        DatasetView(sync: sync, dataset: .catalogs) {
            ScrollView {
                VStack(alignment: .leading, spacing: Spacing.space(5)) {
                    header
                    SearchField(prompt: "출처 이름이나 주제로 찾기", text: $query)
                    grid
                }
                .padding(Spacing.gutter)
                .frame(maxWidth: 448)
                .frame(maxWidth: .infinity)
            }
            .scrollDismissesKeyboard(.immediately)
            .safeAreaInset(edge: .bottom, spacing: 0) { footer }
        }
        .disabled(request.isBusy)
        .foregroundStyle(Color.ink)
        .alert(
            "뉴스레터는 계정이 필요해요",
            isPresented: Binding { onboarding.asking != nil } set: { if !$0 { onboarding.stopAsking() } },
            presenting: onboarding.asking
        ) { newsletter in
            Button("가입하고 구독하기") {
                onboarding.signUp(for: newsletter)
                sheet = .signIn
            }
            Button("RSS만 구독하기", role: .cancel) {}
        } message: { _ in
            Text("뉴스레터는 계정마다 만드는 개인 주소로 받아요. 가입하고 함께 구독할까요?")
        }
        .sheet(item: $sheet) {
            guard isAwaitingAddress else { return }
            isAwaitingAddress = false
            if !addresses.isEmpty { start() }
        } content: { sheet in
            switch sheet {
            case .signIn: SignInSheet(session: session)
            case .address: AddressSheet(sync: sync)
            }
        }
        .closed($sheet, for: session)
        .task(id: onboarding.startsByItself) {
            if onboarding.startsByItself { start() }
        }
    }

    private var header: some View {
        VStack(alignment: .leading, spacing: Spacing.space(2)) {
            Text("관심 있는 출처를\n골라 주세요")
                .textStyle(.uiTitle)
                .accessibilityAddTraits(.isHeader)
            Text("고른 출처의 새 소식이 받은 항목에 카드로 쌓여요.")
                .textStyle(.uiBody)
                .foregroundStyle(Color.inkSecondary)
        }
    }

    @ViewBuilder private var grid: some View {
        let shownFeeds = feeds.filter { sourceMatches(query, name: $0.title, summary: $0.summary) }
        let shownNewsletters = newsletters.filter { sourceMatches(query, name: $0.name, summary: $0.summary) }
        if shownFeeds.isEmpty, shownNewsletters.isEmpty {
            Text("찾는 출처가 없어요.")
                .textStyle(.uiSmall)
                .foregroundStyle(Color.inkMuted)
        } else {
            LazyVGrid(
                columns: Array(repeating: GridItem(.flexible(), spacing: 15, alignment: .top), count: 3), spacing: 20
            ) {
                ForEach(shownFeeds) { feed in
                    tile(.init(kind: .rss, id: feed.url, name: feed.title), imageURL: feed.imageURL)
                }
                ForEach(shownNewsletters) { newsletter in
                    tile(
                        .init(kind: .newsletter, id: newsletter.id, name: newsletter.name),
                        imageURL: newsletter.imageURL)
                }
            }
        }
    }

    private func tile(_ source: Onboarding.Source, imageURL: String?) -> some View {
        let isChosen = onboarding.chosen.contains(source)
        return Button {
            onboarding.tap(source, isAccountUser: isAccountUser)
        } label: {
            VStack(spacing: Spacing.space(2)) {
                SourceImage(url: imageURL, side: 84, radius: Radius.sourceTile)
                    .overlay {
                        if isChosen {
                            RoundedRectangle(cornerRadius: Radius.sourceTile)
                                .strokeBorder(Color.primaryBrand, lineWidth: 3)
                        }
                    }
                    .overlay(alignment: .bottomTrailing) {
                        if isChosen {
                            Image(systemName: "checkmark")
                                .font(.system(size: 12, weight: .bold))
                                .foregroundStyle(Color.onPrimary)
                                .frame(width: 24, height: 24)
                                .background(Color.primaryBrand, in: Circle())
                        }
                    }
                VStack(spacing: 0) {
                    Text(verbatim: source.name)
                        .textStyle(.uiSmall)
                        .lineLimit(2)
                    if source.kind == .newsletter {
                        Text("뉴스레터")
                            .textStyle(.uiSmall)
                            .foregroundStyle(Color.inkMuted)
                    }
                }
                .multilineTextAlignment(.center)
            }
            .frame(maxWidth: .infinity)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(isChosen ? .isSelected : [])
    }

    private var footer: some View {
        let count = onboarding.chosen.count
        return VStack(spacing: Spacing.space(2)) {
            if let failure = request.failure {
                Text(failure)
                    .textStyle(.uiSmall)
                    .foregroundStyle(Color.negative)
            }
            Button(count == 0 ? "하나 이상 골라 주세요" : "\(count)개 골랐어요 · 시작하기", action: start)
                .buttonStyle(PrimaryButtonStyle())
                .disabled(count == 0 || sync.outage != nil)
            if !isAccountUser {
                Button("이미 계정이 있으신가요? 로그인") {
                    onboarding.signIn()
                    sheet = .signIn
                }
                .textStyle(.uiSmall)
                .foregroundStyle(Color.inkSecondary)
                .frame(minHeight: Spacing.targetMin)
            }
        }
        .padding(.horizontal, Spacing.gutter)
        .padding(.top, Spacing.space(8))
        .padding(.bottom, Spacing.space(2))
        .frame(maxWidth: 448)
        .frame(maxWidth: .infinity)
        .background {
            LinearGradient(
                stops: [.init(color: .canvas.opacity(0), location: 0), .init(color: .canvas, location: 0.3)],
                startPoint: .top, endPoint: .bottom
            )
            .ignoresSafeArea()
        }
    }

    private func start() {
        request.run {
            switch try await onboarding.subscribe(with: sync) {
            case .done:
                session.finishOnboarding()
            case .needsAddress:
                isAwaitingAddress = true
                sheet = .address
            }
        }
    }
}

private struct SearchField: View {
    let prompt: LocalizedStringKey
    @Binding var text: String

    var body: some View {
        HStack(spacing: Spacing.space(2)) {
            Image(systemName: "magnifyingglass")
                .foregroundStyle(Color.inkMuted)
                .accessibilityHidden(true)
            TextField(prompt, text: $text)
                .autocorrectionDisabled()
                .submitLabel(.search)
        }
        .modifier(FieldStyle())
    }
}
