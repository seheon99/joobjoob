import AuthenticationServices
import SwiftUI

/// Every way to sign in. It is the whole screen when nobody is signed in, and can be presented to a Guest User, who
/// signs in from it, or to an Account User, who adds a sign-in method from it. It scrolls, and brings no navigation
/// of its own.
struct SignInView: View {
    enum Purpose {
        case signIn
        /// Adds a method to the Account User's account. Providers already linked are left out.
        case link(linked: Set<String>)
    }

    let session: AppSession
    var purpose = Purpose.signIn
    /// Called after it succeeds. Signing in also replaces the `UserSession`, and with it the screen that presented this.
    var onDone: () -> Void = {}
    var configuration = AppConfiguration()

    @Environment(\.authorizationController) private var authorizationController
    @Environment(\.colorScheme) private var colorScheme
    @State private var isBusy = false
    @State private var failure: String?

    private var linked: Set<String>? {
        if case .link(let linked) = purpose { linked } else { nil }
    }

    private var isLinking: Bool { linked != nil }

    private var isSignedOut: Bool {
        if case .signedOut = session.phase { true } else { false }
    }

    var body: some View {
        ScrollView {
            VStack(spacing: Spacing.space(3)) {
                Text(isLinking ? "로그인 방법 추가" : "줍줍")
                    .textStyle(.uiTitle)
                    .padding(.vertical, Spacing.space(6))
                if linked?.contains("apple") != true {
                    AppleSignInButton(style: colorScheme == .dark ? .white : .black) {
                        signIn(with: .apple)
                    }
                    // The button takes its style only when it is made.
                    .id(colorScheme)
                    .frame(height: Spacing.control)
                }
                if configuration.googleClientID != nil, linked?.contains("google") != true {
                    googleButton
                }
                if let failure {
                    Text(failure)
                        .textStyle(.uiSmall)
                        .foregroundStyle(Color.negative)
                }
                Text("또는")
                    .textStyle(.uiSmall)
                    .foregroundStyle(Color.inkMuted)
                EmailSignInForm(session: session, isLinking: isLinking, onDone: onDone)
                if isSignedOut {
                    Button("게스트로 시작하기") {
                        run { try await session.continueAsGuest() }
                    }
                    .textStyle(.uiLabel)
                    .foregroundStyle(Color.inkSecondary)
                    .frame(minHeight: Spacing.targetMin)
                }
                if !isLinking {
                    legalLinks
                }
            }
            .multilineTextAlignment(.center)
            .padding(Spacing.gutter)
            .frame(maxWidth: 448)
            .frame(maxWidth: .infinity)
        }
        .disabled(isBusy)
        .background(Color.canvas)
        .foregroundStyle(Color.ink)
    }

    private var googleButton: some View {
        Button {
            signIn(with: .google)
        } label: {
            HStack(spacing: Spacing.space(2)) {
                Image(.googleMark)
                    .resizable()
                    .frame(width: IconSize.medium, height: IconSize.medium)
                    .accessibilityHidden(true)
                Text("Google 계정으로 계속하기")
                    .textStyle(.uiLabel)
            }
            .frame(maxWidth: .infinity, minHeight: Spacing.control)
            .background(Color.surface, in: Capsule())
            .overlay(Capsule().stroke(Color.hairline))
        }
    }

    @ViewBuilder private var legalLinks: some View {
        if let domain = configuration.webDomain, let web = URL(string: "https://\(domain)") {
            HStack(spacing: Spacing.space(4)) {
                Link("이용약관", destination: web.appending(path: "terms"))
                Link("개인정보 처리방침", destination: web.appending(path: "privacy"))
                    .bold()
            }
            .textStyle(.uiSmall)
            .tint(Color.inkMuted)
            .frame(minHeight: Spacing.targetMin)
        }
    }

    private func signIn(with provider: SocialProvider) {
        run {
            let nonce = try await session.signInNonce()
            let idToken =
                switch provider {
                case .apple: try await appleIDToken(nonce: nonce, from: authorizationController)
                case .google: try await googleIDToken(nonce: nonce)
                }
            guard let idToken else { return }
            if isLinking {
                try await session.link(provider, idToken: idToken)
            } else {
                try await session.signIn(with: provider, idToken: idToken)
            }
            onDone()
        }
    }

    private func run(_ action: @escaping () async throws -> Void) {
        guard !isBusy else { return }
        isBusy = true
        failure = nil
        Task {
            do {
                try await action()
            } catch let error as SessionFailure {
                failure = error.message
            } catch {
                // Apple's or Google's own.
                failure = SessionFailure(isLinking ? .link : .signIn, because: error).message
            }
            isBusy = false
        }
    }
}
