import SwiftData
import SwiftUI

/// 카탈로그: the sources the operator offers.
struct CatalogScreen: View {
    let session: AppSession
    let user: UserSession

    private enum SheetKind: Identifiable {
        case feed(String)
        case signIn
        case address(newsletter: String)
        case request

        var id: String {
            switch self {
            case .feed(let url): "feed \(url)"
            case .signIn: "sign-in"
            case .address(let newsletter): "address \(newsletter)"
            case .request: "request"
            }
        }
    }

    @Query(sort: \CatalogFeed.position) private var feeds: [CatalogFeed]
    @Query(sort: \CatalogNewsletter.position) private var newsletters: [CatalogNewsletter]
    @Query(sort: \RssSubscription.position) private var subscriptions: [RssSubscription]
    @Query private var users: [User]
    @Query private var addresses: [PersonalAddress]
    @State private var query: String
    @State private var sheet: SheetKind?
    @State private var removed: RemovedFeed?
    @State private var busy: String?
    @State private var failure: String?
    @State private var copied: String?

    init(session: AppSession, user: UserSession, query: String = "") {
        self.session = session
        self.user = user
        _query = State(initialValue: query)
    }

    private var sync: SyncCoordinator { user.sync }
    private var needle: String { query.trimmingCharacters(in: .whitespaces) }

    var body: some View {
        DatasetView(sync: sync, dataset: .catalogs) {
            list
        }
        .navigationTitle("카탈로그")
        .navigationBarTitleDisplayMode(.inline)
        .searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: "이름이나 주제로 찾기")
        .sheet(item: $sheet) { sheet in
            switch sheet {
            case .feed(let url):
                FeedImportSheet(sync: sync, address: url)
            case .signIn:
                SignInSheet(session: session)
            case .address(let newsletter):
                AddressSheet(sync: sync, newsletter: newsletter)
            case .request:
                NewsletterRequestSheet(sync: sync)
            }
        }
        .onChange(of: session.openedLink) {
            if session.openedLink != nil { sheet = nil }
        }
    }

    private func matches(_ name: String, _ description: String?) -> Bool {
        needle.isEmpty || name.localizedCaseInsensitiveContains(needle)
            || description?.localizedCaseInsensitiveContains(needle) == true
    }

    private var list: some View {
        let shownFeeds = feeds.filter { matches($0.title, $0.summary) }
        let shownNewsletters = newsletters.filter { matches($0.name, $0.summary) }
        return List {
            Section {
            } footer: {
                VStack(alignment: .leading, spacing: Spacing.space(2)) {
                    Text("운영자가 고른 출처예요. 뉴스레터는 카탈로그에 있는 것만 구독할 수 있어요.")
                    if let failure {
                        Text(failure).foregroundStyle(Color.negative)
                    }
                    if let copied {
                        Text(copied)
                    }
                }
                .textStyle(.uiSmall)
            }
            if !shownFeeds.isEmpty {
                Section("RSS") {
                    ForEach(shownFeeds) { row($0) }
                }
            }
            if !shownNewsletters.isEmpty {
                Section("뉴스레터") {
                    ForEach(shownNewsletters) { row($0) }
                }
            }
            if !needle.isEmpty, shownFeeds.isEmpty, shownNewsletters.isEmpty {
                Text("찾는 출처가 없어요.")
                    .textStyle(.uiSmall)
                    .foregroundStyle(Color.inkMuted)
            }
            Section {
                Button("찾는 뉴스레터가 없나요? 추가 요청하기") {
                    sheet = users.first?.isLinked == false ? .signIn : .request
                }
                .textStyle(.uiBody)
                .disabled(sync.outage != nil)
            }
        }
        .scrollContentBackground(.hidden)
        .unsubscribeNotice($removed, sync: sync, failure: $failure)
    }

    private func row(_ feed: CatalogFeed) -> some View {
        let detail = [urlHost(feed.url), feed.summary].compactMap(\.self).joined(separator: " · ")
        return SourceRow(name: feed.title, detail: detail) {
            if let subscription = subscriptions.first(where: { $0.url == feed.url }) {
                UnsubscribeButton(
                    sync: sync, id: subscription.id, url: feed.url, title: feed.title, removed: $removed,
                    failure: $failure)
            } else {
                Button("구독") { sheet = .feed(feed.url) }
                    .buttonStyle(RowButtonStyle(isPrimary: true))
                    .disabled(sync.outage != nil)
                    .accessibilityLabel("\(feed.title) 구독 설정")
            }
        }
    }

    private func row(_ newsletter: CatalogNewsletter) -> some View {
        let state = newsletter.state
        let detail = [
            newsletter.summary,
            state == .active ? nil : state?.label,
            state == .needsAction ? String(localized: "받은 메일에서 확인 메일을 열거나 아래 정보로 직접 가입해 주세요.") : nil,
        ].compactMap(\.self).filter { !$0.isEmpty }.joined(separator: " · ")
        return VStack(alignment: .leading, spacing: Spacing.space(2)) {
            SourceRow(name: newsletter.name, detail: detail) {
                if state == .active {
                    Text(SubscriptionState.active.label)
                        .textStyle(.uiSmall)
                        .foregroundStyle(Color.inkMuted)
                } else {
                    Button(state == nil ? "구독" : "다시 시도") { subscribe(newsletter) }
                        .buttonStyle(RowButtonStyle(isPrimary: true))
                        .disabled(sync.outage != nil || busy != nil)
                }
            }
            if let signup = newsletter.signup {
                signupDetails(signup)
            }
        }
    }

    /// What to fill into the newsletter's own form, when signing up takes the reader's hand.
    private func signupDetails(_ signup: ManualSignup) -> some View {
        let fields: [(String, String?)] = [
            (String(localized: "가입 주소"), signup.url),
            (String(localized: "이메일"), signup.address),
            (String(localized: "이름"), signup.displayName),
        ]
        return VStack(alignment: .leading, spacing: Spacing.space(1)) {
            ForEach(fields, id: \.0) { label, value in
                if let value {
                    HStack {
                        VStack(alignment: .leading) {
                            Text(label).textStyle(.uiSmall).foregroundStyle(Color.inkMuted)
                            Text(verbatim: value).textStyle(.uiSmall).lineLimit(1)
                        }
                        Spacer()
                        Button("복사") {
                            UIPasteboard.general.string = value
                            copied = String(localized: "\(label)을(를) 복사했어요.")
                        }
                        .buttonStyle(RowButtonStyle())
                        .accessibilityLabel("\(label) 복사")
                    }
                }
            }
            if let page = webURL(signup.url) {
                Link("가입 페이지 열기", destination: page)
                    .textStyle(.uiSmall)
                    .buttonStyle(.borderless)
                    .frame(minHeight: Spacing.targetMin)
            }
        }
        .padding(Spacing.space(3))
        .background(Color.fill, in: RoundedRectangle(cornerRadius: Radius.medium))
    }

    /// A first subscription waits on signing in (a guest) or on making the personal address.
    private func subscribe(_ newsletter: CatalogNewsletter) {
        let id = newsletter.id
        if newsletter.state == nil, let me = users.first {
            if !me.isLinked {
                sheet = .signIn
                return
            }
            if addresses.isEmpty {
                sheet = .address(newsletter: id)
                return
            }
        }
        busy = id
        failure = nil
        Task {
            do {
                try await sync.subscribeNewsletter(id)
            } catch let error as ActionFailure where error.status == 409 {
                sheet = .address(newsletter: id)
            } catch {
                failure = error.localizedDescription
            }
            busy = nil
        }
    }
}

/// 추가 요청: ask for a newsletter the Catalog doesn't have.
private struct NewsletterRequestSheet: View {
    let sync: SyncCoordinator

    @Environment(\.dismiss) private var dismiss
    @State private var name = ""
    @State private var url = ""
    @State private var sent: String?
    @State private var isBusy = false
    @State private var failure: String?

    var body: some View {
        NavigationStack {
            Group {
                if let sent {
                    ContentUnavailableView {
                        Label("추가 요청을 보냈어요!", systemImage: "checkmark.circle")
                            .textStyle(.uiHeading)
                    } description: {
                        Text("\(sent) 요청을 검토한 뒤 빠른 시일 안에 카탈로그에 추가할게요.")
                            .textStyle(.uiBody)
                    } actions: {
                        Button("확인") { dismiss() }
                            .buttonStyle(.borderedProminent)
                    }
                } else {
                    form
                }
            }
            .navigationTitle("추가 요청")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("닫기") { dismiss() }
                }
            }
        }
    }

    private var form: some View {
        Form {
            Section {
                TextField("뉴스레터 이름", text: $name)
                TextField("구독 페이지 주소 (선택)", text: $url)
                    .textContentType(.URL)
                    .keyboardType(.URL)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
            } header: {
                Text("보고 싶은 뉴스레터를 알려 주세요. 검토한 뒤 빠른 시일 안에 추가할게요.")
            } footer: {
                if let failure {
                    Text(failure).foregroundStyle(Color.negative)
                }
            }
            Button("요청 보내기", action: send)
                .disabled(isBusy || sync.outage != nil || name.trimmingCharacters(in: .whitespaces).isEmpty)
        }
    }

    private func send() {
        let name = name.trimmingCharacters(in: .whitespaces)
        // The API keeps one free-text field; the address, when given, follows the name.
        let text = [name, url.trimmingCharacters(in: .whitespaces)].filter { !$0.isEmpty }.joined(separator: " ")
        isBusy = true
        failure = nil
        Task {
            do {
                try await sync.requestNewsletter(text)
                sent = name
            } catch {
                failure = error.localizedDescription
            }
            isBusy = false
        }
    }
}
