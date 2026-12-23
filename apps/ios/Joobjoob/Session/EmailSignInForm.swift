import SwiftUI

/// An email address, then the 6-digit code from the mail sent to it. The mailed link does the same as the code.
struct EmailSignInForm: View {
    let session: AppSession
    /// Adds the address to the Account User's account instead of signing in.
    let isLinking: Bool
    var onDone: () -> Void = {}

    @State private var email = ""
    @State private var code = ""
    /// When the last mail was sent; nil while asking for the address.
    @State private var sentAt: Date?
    @State private var isBusy = false
    @State private var failure: String?

    /// The API refuses another mail to the same address sooner than this.
    private static let resendAfter: TimeInterval = 60

    var body: some View {
        VStack(spacing: Spacing.space(2)) {
            if let sentAt {
                codeFields(sentAt: sentAt)
            } else {
                addressFields
            }
            if let failure {
                Text(failure)
                    .textStyle(.uiSmall)
                    .foregroundStyle(Color.negative)
            }
        }
        .disabled(isBusy)
    }

    @ViewBuilder private var addressFields: some View {
        TextField("이메일", text: $email)
            .textContentType(.emailAddress)
            .keyboardType(.emailAddress)
            .textInputAutocapitalization(.never)
            .autocorrectionDisabled()
            .submitLabel(.send)
            .onSubmit(send)
            .modifier(FieldStyle())
        Button(isLinking ? "연결 링크 받기" : "로그인 링크 받기", action: send)
            .buttonStyle(PrimaryButtonStyle())
            .disabled(address.isEmpty)
    }

    @ViewBuilder private func codeFields(sentAt: Date) -> some View {
        Text("\(address) 로 메일을 보냈어요. 메일의 링크를 열거나 6자리 코드를 입력해 주세요.")
            .textStyle(.uiSmall)
            .foregroundStyle(Color.inkSecondary)
            .multilineTextAlignment(.center)
        TextField("6자리 코드", text: $code)
            .textContentType(.oneTimeCode)
            .keyboardType(.numberPad)
            .modifier(FieldStyle())
        Button(isLinking ? "연결하기" : "로그인", action: confirm)
            .buttonStyle(PrimaryButtonStyle())
            .disabled(code.wholeMatch(of: /\d{6}/) == nil)
        HStack(spacing: Spacing.space(4)) {
            TimelineView(.periodic(from: sentAt, by: 1)) { timeline in
                let left = Int((Self.resendAfter - timeline.date.timeIntervalSince(sentAt)).rounded(.up))
                Button(left > 0 ? "다시 보내기 (\(left)초)" : "다시 보내기", action: send)
                    .disabled(left > 0)
            }
            Button("다른 주소 쓰기") {
                self.sentAt = nil
                code = ""
                failure = nil
            }
        }
        .textStyle(.uiSmall)
        .foregroundStyle(Color.inkSecondary)
        .frame(minHeight: Spacing.targetMin)
    }

    private var address: String { email.trimmingCharacters(in: .whitespaces) }

    private func send() {
        guard !address.isEmpty else { return }
        run {
            try await session.sendSignInMail(to: address)
            sentAt = .now
        }
    }

    private func confirm() {
        run {
            let proof = EmailProof.code(email: address, code: code)
            if isLinking {
                try await session.linkEmail(with: proof)
            } else {
                try await session.signIn(with: proof)
            }
            onDone()
        }
    }

    private func run(_ action: @escaping () async throws -> Void) {
        isBusy = true
        failure = nil
        Task {
            do {
                try await action()
            } catch {
                failure = error.localizedDescription
            }
            isBusy = false
        }
    }
}

private struct FieldStyle: ViewModifier {
    func body(content: Content) -> some View {
        content
            .textStyle(.uiBody)
            .multilineTextAlignment(.leading)
            .padding(.horizontal, Spacing.space(4))
            .frame(minHeight: Spacing.control)
            .overlay(RoundedRectangle(cornerRadius: Radius.small).stroke(Color.hairline))
    }
}

struct PrimaryButtonStyle: ButtonStyle {
    @Environment(\.isEnabled) private var isEnabled

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .textStyle(.uiLabel)
            .foregroundStyle(Color.onPrimary)
            .frame(maxWidth: .infinity, minHeight: Spacing.control)
            .background(Color.primaryBrand, in: Capsule())
            .opacity(isEnabled ? (configuration.isPressed ? 0.8 : 1) : 0.5)
    }
}
