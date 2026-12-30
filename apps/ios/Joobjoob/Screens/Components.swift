import SafariServices
import SwiftUI

/// What a screen asks on the user's behalf, one at a time: whether it is under way, and why the last one failed.
@MainActor
@Observable
final class UserRequest {
    private(set) var isBusy = false
    var failure: String?

    /// `report` is for a screen that shows the failure somewhere else: it gets nil as the request starts.
    func run(_ work: @escaping () async throws -> Void, report: @escaping (String?) -> Void = { _ in }) {
        guard !isBusy else { return }
        isBusy = true
        failure = nil
        report(nil)
        Task {
            do {
                try await work()
            } catch {
                failure = error.localizedDescription
                report(failure)
            }
            isBusy = false
        }
    }
}

/// A source's image, as the Catalog has it, or a neutral placeholder while there is none.
struct SourceImage: View {
    let url: String?
    var side: CGFloat = 40
    var radius = Radius.tile

    var body: some View {
        AsyncImage(url: url.flatMap(URL.init(string:))) { image in
            image.resizable().scaledToFill()
        } placeholder: {
            Image(systemName: "newspaper")
                .font(.system(size: side * 0.4))
                .foregroundStyle(Color.inkMuted)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(Color.fill)
        }
        .frame(width: side, height: side)
        .clipShape(RoundedRectangle(cornerRadius: radius))
        .accessibilityHidden(true)
    }
}

/// A source, or anything listed like one: its image, a name and a line under it.
struct SourceRow<Trailing: View>: View {
    let name: String
    var detail: String?
    let image: SourceImage
    @ViewBuilder var trailing: () -> Trailing

    var body: some View {
        HStack(spacing: Spacing.space(3)) {
            image
            VStack(alignment: .leading, spacing: Spacing.space(1)) {
                Text(name)
                    .textStyle(.uiLabel)
                    .foregroundStyle(Color.ink)
                    .lineLimit(2)
                if let detail {
                    Text(detail)
                        .textStyle(.uiSmall)
                        .foregroundStyle(Color.inkMuted)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            trailing()
        }
        .frame(minHeight: Spacing.targetMin)
    }
}

extension SourceRow where Trailing == EmptyView {
    init(name: String, detail: String? = nil, image: SourceImage) {
        self.init(name: name, detail: detail, image: image) { EmptyView() }
    }
}

/// The original page, inside the app.
struct SafariView: UIViewControllerRepresentable {
    let url: URL

    func makeUIViewController(context: Context) -> SFSafariViewController {
        SFSafariViewController(url: url)
    }

    func updateUIViewController(_ controller: SFSafariViewController, context: Context) {}
}

struct OpenedPage: Identifiable {
    let url: URL
    var id: URL { url }

    init?(_ address: String) {
        guard let url = webURL(address) else { return nil }
        self.url = url
    }
}

extension View {
    func safariSheet(_ page: Binding<OpenedPage?>) -> some View {
        sheet(item: page) { SafariView(url: $0.url).ignoresSafeArea() }
    }

    /// Only one sheet can be up: one of a screen's gives way to the sign-in link the app was opened with.
    func closed<Item>(_ item: Binding<Item?>, for session: AppSession) -> some View {
        onChange(of: session.openedLink) {
            if session.openedLink != nil { item.wrappedValue = nil }
        }
    }

    func closed(_ isPresented: Binding<Bool>, for session: AppSession) -> some View {
        onChange(of: session.openedLink) {
            if session.openedLink != nil { isPresented.wrappedValue = false }
        }
    }
}

/// A sheet over `SignInView`, which brings no navigation of its own.
struct SignInSheet: View {
    let session: AppSession
    var purpose = SignInView.Purpose.signIn

    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            SignInView(session: session, purpose: purpose, onDone: { dismiss() })
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("닫기") { dismiss() }
                    }
                }
        }
    }
}

/// A short message over the bottom of the screen.
struct Toast: View {
    let message: String
    var actionTitle: LocalizedStringKey?
    var action: () -> Void = {}

    var body: some View {
        HStack(spacing: Spacing.space(2)) {
            Text(message)
                .textStyle(.uiBody)
                .foregroundStyle(Color.canvas)
            if let actionTitle {
                Button(actionTitle, action: action)
                    .textStyle(.uiLabel)
                    .foregroundStyle(Color.inversePrimary)
                    .frame(minHeight: Spacing.targetMin)
            }
        }
        .padding(.horizontal, Spacing.space(4))
        .padding(.vertical, Spacing.space(2))
        .frame(minHeight: Spacing.control)
        .background(Color.ink, in: RoundedRectangle(cornerRadius: Radius.small))
        .padding(Spacing.space(4))
    }
}

struct LegalLinks: View {
    var configuration = AppConfiguration()

    var body: some View {
        if let domain = configuration.webDomain, let web = URL(string: "https://\(domain)") {
            HStack(spacing: Spacing.space(4)) {
                Link("이용약관", destination: web.appending(path: "terms"))
                Link("개인정보 처리방침", destination: web.appending(path: "privacy"))
                    .bold()
            }
            .textStyle(.uiSmall)
            .tint(Color.inkMuted)
            .frame(maxWidth: .infinity, minHeight: Spacing.targetMin)
        }
    }
}
