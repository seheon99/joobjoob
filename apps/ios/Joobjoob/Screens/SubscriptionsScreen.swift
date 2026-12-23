import SwiftData
import SwiftUI

extension SubscriptionState {
    var label: String {
        switch self {
        case .requested: String(localized: "신청 중")
        case .confirming: String(localized: "확인 중")
        case .active: String(localized: "구독 중")
        case .needsAction: String(localized: "조치 필요")
        case .stale: String(localized: "소식 없음")
        case .unsubscribed: String(localized: "구독 해지")
        }
    }
}

extension NewsletterRequestStatus {
    var label: String {
        switch self {
        case .requested: String(localized: "요청함")
        case .added: String(localized: "추가됨")
        case .declined: String(localized: "추가하지 않음")
        }
    }
}

func shortDate(_ date: Date) -> String {
    date.formatted(Date.FormatStyle(date: .numeric, time: .omitted, locale: Locale(identifier: "ko_KR")))
}

/// 구독: the feeds and newsletters subscribed to, the mail that didn't become articles, and the ways to add more.
struct SubscriptionsScreen: View {
    let session: AppSession
    let user: UserSession

    private enum Destination: Hashable {
        case catalog(query: String)
        case mail(UUID)
    }

    @Query(sort: \RssSubscription.position) private var feeds: [RssSubscription]
    @Query(sort: \NewsletterSubscription.position) private var newsletters: [NewsletterSubscription]
    @Query(sort: \NewsletterRequest.position) private var requests: [NewsletterRequest]
    @Query(sort: \Mail.receivedAt, order: .reverse) private var mails: [Mail]
    @State private var path: [Destination] = []
    @State private var isImporting = false
    @State private var removed: RemovedFeed?
    @State private var failure: String?
    @State private var busyNewsletter: String?
    @Environment(\.openURL) private var openURL

    private var sync: SyncCoordinator { user.sync }

    var body: some View {
        NavigationStack(path: $path) {
            DatasetView(sync: sync, dataset: .subscriptions) {
                list
            }
            .navigationTitle("구독")
            .navigationDestination(for: Destination.self) { destination in
                switch destination {
                case .catalog(let query):
                    CatalogScreen(session: session, user: user, query: query)
                case .mail(let id):
                    if let mail = mails.first(where: { $0.id == id }) {
                        MailScreen(sync: sync, mail: mail)
                    }
                }
            }
            // Without a snapshot there is no list to add from, but the Catalog has its own.
            .toolbar {
                NavigationLink(value: Destination.catalog(query: "")) {
                    Text("카탈로그")
                }
            }
        }
        .sheet(isPresented: $isImporting) {
            FeedImportSheet(sync: sync)
        }
        .closed($isImporting, for: session)
    }

    private var list: some View {
        List {
            Section {
                NavigationLink(value: Destination.catalog(query: "")) {
                    entry("카탈로그에서 고르기", "운영자가 고른 뉴스레터와 RSS")
                }
                Button {
                    isImporting = true
                } label: {
                    entry("직접 가져오기", "RSS나 Atom 피드 주소로 추가")
                }
                .disabled(sync.outage != nil)
            } footer: {
                if let failure {
                    Text(failure).foregroundStyle(Color.negative)
                }
            }
            Section("구독 중인 피드 \(feeds.count)") {
                if feeds.isEmpty {
                    Text("등록한 출처가 없어요.")
                        .textStyle(.uiSmall)
                        .foregroundStyle(Color.inkMuted)
                }
                ForEach(feeds) { feed in
                    SourceRow(name: feed.title, detail: urlHost(feed.url)) {
                        UnsubscribeButton(
                            sync: sync, id: feed.id, url: feed.url, title: feed.title, removed: $removed,
                            failure: $failure)
                    }
                }
            }
            if !newsletters.isEmpty || !requests.isEmpty {
                Section("구독 중인 뉴스레터 \(newsletters.count + requests.count)") {
                    ForEach(newsletters) { newsletter in
                        row(newsletter)
                    }
                    ForEach(requests) { request in
                        row(request)
                    }
                }
            }
            if !mails.isEmpty {
                Section("받은 메일 \(mails.count)") {
                    ForEach(mails) { mail in
                        NavigationLink(value: Destination.mail(mail.id)) {
                            VStack(alignment: .leading, spacing: Spacing.space(1)) {
                                Text(verbatim: mail.subject ?? String(localized: "(제목 없음)"))
                                    .textStyle(.uiLabel)
                                    .lineLimit(2)
                                Text(verbatim: "\(mail.from) · \(shortDate(mail.receivedAt))")
                                    .textStyle(.uiSmall)
                                    .foregroundStyle(Color.inkMuted)
                                    .lineLimit(1)
                            }
                        }
                    }
                }
            }
        }
        .scrollContentBackground(.hidden)
        .unsubscribeNotice($removed, sync: sync, failure: $failure)
    }

    private func entry(_ title: LocalizedStringKey, _ detail: LocalizedStringKey) -> some View {
        VStack(alignment: .leading, spacing: Spacing.space(1)) {
            Text(title)
                .textStyle(.uiLabel)
                .foregroundStyle(Color.ink)
            Text(detail)
                .textStyle(.uiSmall)
                .foregroundStyle(Color.inkMuted)
        }
    }

    private func row(_ newsletter: NewsletterSubscription) -> some View {
        let detail = [
            newsletter.state.label,
            newsletter.latestLetterAt.map { String(localized: "최근 레터 \(shortDate($0))") },
            newsletter.lastError,
        ].compactMap(\.self).joined(separator: " · ")
        return SourceRow(name: newsletter.name, detail: detail) {
            if newsletter.actions.contains(.retry) {
                Button("다시 시도") {
                    run(newsletter.newsletterID) { try await sync.subscribeNewsletter(newsletter.newsletterID) }
                }
                .buttonStyle(RowButtonStyle())
                .disabled(sync.outage != nil || busyNewsletter != nil)
            } else if newsletter.actions.contains(.unsubscribe), let link = unsubscribeLink(newsletter) {
                Button("구독 해지") {
                    // The link opens the publisher's page itself; this only records that the user went there.
                    openURL(link)
                    run(newsletter.newsletterID) { try await sync.markUnsubscribed(newsletter.newsletterID) }
                }
                .buttonStyle(RowButtonStyle())
                .disabled(sync.outage != nil || busyNewsletter != nil)
            }
        }
    }

    private func unsubscribeLink(_ newsletter: NewsletterSubscription) -> URL? {
        guard let url = newsletter.unsubscribeURL.flatMap(URL.init(string:)),
            ["http", "https", "mailto"].contains(url.scheme?.lowercased())
        else { return nil }
        return url
    }

    private func row(_ request: NewsletterRequest) -> some View {
        let detail = [request.status.label, request.reason].compactMap(\.self).joined(separator: " · ")
        return SourceRow(name: request.nameOrUrl, detail: detail) {
            if request.status == .added, request.newsletterID != nil {
                Button("카탈로그에서 보기") {
                    path.append(.catalog(query: request.name ?? ""))
                }
                .buttonStyle(RowButtonStyle())
            }
        }
    }

    private func run(_ newsletter: String, _ action: @escaping () async throws -> Void) {
        busyNewsletter = newsletter
        failure = nil
        Task {
            do {
                try await action()
            } catch {
                failure = error.localizedDescription
            }
            busyNewsletter = nil
        }
    }
}

/// A Mail's body, fetched when opened; it isn't kept.
private struct MailScreen: View {
    let sync: SyncCoordinator
    let mail: Mail

    @State private var content: (html: String?, text: String?)?
    @State private var failure: String?

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            VStack(alignment: .leading, spacing: Spacing.space(1)) {
                Text(verbatim: mail.subject ?? String(localized: "(제목 없음)"))
                    .textStyle(.uiHeading)
                Text(verbatim: "\(mail.from) · \(shortDate(mail.receivedAt))")
                    .textStyle(.uiSmall)
                    .foregroundStyle(Color.inkMuted)
            }
            .padding(.horizontal, Spacing.gutter)
            .padding(.vertical, Spacing.space(3))
            Divider()
            if let content {
                LetterContent(html: content.html, text: content.text)
            } else if let failure {
                Text(failure)
                    .textStyle(.uiBody)
                    .foregroundStyle(Color.negative)
                    .padding(Spacing.gutter)
            } else {
                LoadingView()
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(Color.canvas)
        .navigationTitle("받은 메일")
        .navigationBarTitleDisplayMode(.inline)
        .task {
            do {
                content = try await sync.readMail(mail.id)
            } catch {
                failure = error.localizedDescription
            }
        }
    }
}
