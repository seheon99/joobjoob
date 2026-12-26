import SwiftUI

/// Asks before using a sign-in link, naming its address, so nobody is signed in to someone else's without seeing it.
struct SignInLinkView: View {
    let session: AppSession
    let linkToken: String

    @State private var preview: SignInLinkPreview?
    @State private var request = UserRequest()

    var body: some View {
        VStack(spacing: Spacing.space(4)) {
            Text(preview?.isForLinking == true ? "이메일 연결" : "이메일 로그인")
                .textStyle(.uiHeading)
            if let preview {
                Text(preview.email)
                    .textStyle(.uiLabel)
                Text(preview.isForLinking ? "이 주소를 내 계정에 연결할까요?" : "이 주소로 로그인할까요?")
                    .textStyle(.uiBody)
                    .foregroundStyle(Color.inkSecondary)
                Button(preview.isForLinking ? "연결하기" : "로그인") {
                    confirm(preview)
                }
                .buttonStyle(PrimaryButtonStyle())
                .disabled(request.isBusy)
            } else if request.failure == nil {
                ProgressView()
            }
            if let failure = request.failure {
                Text(failure)
                    .textStyle(.uiBody)
                    .foregroundStyle(Color.negative)
                if preview == nil {
                    Text("계정에 이메일을 연결하는 중이라면, 메일을 요청한 화면에서 6자리 코드를 입력해 주세요.")
                        .textStyle(.uiSmall)
                        .foregroundStyle(Color.inkSecondary)
                }
            }
            Button("닫기") { session.dismissLink() }
                .textStyle(.uiLabel)
                .foregroundStyle(Color.inkSecondary)
                .frame(minHeight: Spacing.targetMin)
        }
        .multilineTextAlignment(.center)
        .padding(Spacing.gutter)
        .presentationDetents([.medium, .large])
        .task {
            do {
                preview = try await session.preview(linkToken: linkToken)
            } catch {
                request.failure = error.localizedDescription
            }
        }
    }

    private func confirm(_ preview: SignInLinkPreview) {
        request.run {
            // Each closes this on success, by taking the link.
            if preview.isForLinking {
                try await session.linkEmail(with: .link(linkToken))
            } else {
                try await session.signIn(with: .link(linkToken))
            }
        }
    }
}
