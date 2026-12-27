import GoogleSignIn
import SwiftData
import SwiftUI

@main
struct JoobjoobApp: App {
    private let configuration = AppConfiguration()
    /// Nil in a build without `API_BASE_URL`.
    @State private var session = AppConfiguration().apiBaseURL.map { AppSession(baseURL: $0) }

    init() {
        styleBars()
    }

    var body: some Scene {
        WindowGroup {
            Group {
                if let session {
                    RootView(session: session)
                } else {
                    PlaceholderView()
                }
            }
            // Interface text with no style of its own.
            .font(.custom(TextStyle.uiBody.fontName, size: TextStyle.uiBody.size, relativeTo: .body))
            .tint(Color.primaryBrand)
            // Universal Links arrive here too.
            .onOpenURL { url in
                if session?.open(url, webDomain: configuration.webDomain) != true {
                    GIDSignIn.sharedInstance.handle(url)
                }
            }
        }
    }
}

private struct RootView: View {
    let session: AppSession

    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        Group {
            switch session.phase {
            case .starting:
                ProgressView()
            case .failedToStart:
                VStack(spacing: Spacing.space(4)) {
                    Text("줍줍을 시작하지 못했어요.")
                        .textStyle(.uiBody)
                    Button("다시 시도") {
                        Task { await session.foreground() }
                    }
                    .frame(minHeight: Spacing.targetMin)
                }
            case .signedOut:
                SignInView(session: session)
            case .signedIn(let user):
                Group {
                    if let onboarding = session.onboarding {
                        OnboardingScreen(session: session, user: user, onboarding: onboarding)
                    } else {
                        MainView(session: session, user: user)
                    }
                }
                .modelContainer(user.store)
                .id(user.id)
            }
        }
        .sheet(item: openedLink) { link in
            SignInLinkView(session: session, linkToken: link.id)
        }
        .task { await session.start() }
        .onChange(of: scenePhase) {
            if scenePhase == .active {
                Task { await session.foreground() }
            }
        }
    }

    /// Held back until it is known who is signed in.
    private var openedLink: Binding<OpenedLink?> {
        Binding {
            switch session.phase {
            case .signedOut, .signedIn: session.openedLink.map(OpenedLink.init)
            case .starting, .failedToStart: nil
            }
        } set: { link in
            if link == nil { session.dismissLink() }
        }
    }
}

private struct OpenedLink: Identifiable {
    let id: String
}

/// Stands in for a build that wasn't given `API_BASE_URL`.
private struct PlaceholderView: View {
    var body: some View {
        Text("줍줍")
            .textStyle(.uiTitle)
            .foregroundStyle(Color.ink)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(Color.canvas)
    }
}

/// Navigation titles and tab labels in the interface typeface, still following Dynamic Type.
@MainActor
private func styleBars() {
    func scaled(_ style: TextStyle, _ size: CGFloat, _ relativeTo: UIFont.TextStyle) -> [NSAttributedString.Key: Any] {
        [.font: UIFontMetrics(forTextStyle: relativeTo).scaledFont(for: style.uiFont(size: size))]
    }
    let bar = UINavigationBar.appearance()
    bar.titleTextAttributes = scaled(.uiHeading, 17, .headline)
    bar.largeTitleTextAttributes = scaled(.uiTitle, 32, .largeTitle)
    UITabBarItem.appearance().setTitleTextAttributes(
        [.font: TextStyle.uiLabel.uiFont(size: 10)], for: .normal)
    UISegmentedControl.appearance().setTitleTextAttributes(scaled(.uiSmall, 13, .footnote), for: .normal)
}
