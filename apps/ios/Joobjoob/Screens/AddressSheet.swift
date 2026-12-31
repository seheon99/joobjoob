import SwiftData
import SwiftUI
import UIKit

/// What may be typed as a personal address handle.
func addressHandle(_ text: String) -> String {
    String(text.lowercased().filter { $0.isASCII && ($0.isLetter || $0.isNumber) }.prefix(20))
}

/// Making the personal address: pick a name and handle, confirm it, since it can't be changed, then create it, and
/// subscribe to `newsletter` in the same go when there is one.
struct AddressSheet: View {
    let sync: SyncCoordinator
    var newsletter: String?

    @Environment(\.dismiss) private var dismiss
    @Query private var addresses: [PersonalAddress]
    @State private var displayName = ""
    @State private var handle = ""
    @State private var suggestedAddress: String?
    @State private var suggestedHandle: String?
    @State private var isConfirming = false
    @State private var isDone = false
    @State private var request = UserRequest()

    private var isValidHandle: Bool { (3...20).contains(handle.count) }

    private var createLabel: LocalizedStringKey { newsletter == nil ? "주소 만들기" : "주소 만들고 구독하기" }
    private var currentSuggestedAddress: String? {
        guard suggestedHandle == handle else { return nil }
        return suggestedAddress
    }

    var body: some View {
        NavigationStack {
            Group {
                if isDone {
                    done
                } else {
                    form
                }
            }
            .navigationTitle("뉴스레터 주소")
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
            Section("뉴스레터를 받을 이메일 주소를 만들어 봐요.") {
                TextField("이름", text: $displayName)
                TextField("영문 소문자, 숫자 3~20자", text: $handle)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .keyboardType(.asciiCapable)
                    .accessibilityLabel("아이디")
                    .onChange(of: handle) { handle = addressHandle(handle) }
            }
            Section {
                if let currentSuggestedAddress {
                    Text(verbatim: currentSuggestedAddress)
                        .textStyle(.uiLabel)
                }
            } footer: {
                if let failure = request.failure {
                    Text(failure).foregroundStyle(Color.negative)
                }
            }
            Button(createLabel) { isConfirming = true }
                .buttonStyle(.borderedProminent)
                .disabled(
                    !isValidHandle || currentSuggestedAddress == nil || request.isBusy || sync.outage != nil
                )
        }
        .task(id: handle) {
            suggestedAddress = nil
            suggestedHandle = nil
            guard isValidHandle, (try? await Task.sleep(for: .milliseconds(300))) != nil else { return }
            do {
                let suggestion = try await sync.addressSuggestion(handle: handle)
                guard !Task.isCancelled else { return }
                suggestedAddress = suggestion.address
                suggestedHandle = handle
                if displayName.isEmpty { displayName = suggestion.displayName }
                request.failure = nil
            } catch {
                if !Task.isCancelled { request.failure = error.localizedDescription }
            }
        }
        .alert("메일 주소 확인", isPresented: $isConfirming) {
            Button("취소", role: .cancel) {}
            Button(createLabel, action: create)
        } message: {
            Text("\(currentSuggestedAddress ?? "") 주소를 만들게요. 주소를 한 번 만든 뒤에는 바꿀 수 없어요.")
        }
    }

    private var done: some View {
        ContentUnavailableView {
            Label(newsletter == nil ? "주소를 만들었어요!" : "주소를 만들고 구독했어요!", systemImage: "checkmark.circle")
                .textStyle(.uiHeading)
        } description: {
            VStack(spacing: Spacing.space(2)) {
                Text(verbatim: addresses.first?.address ?? "")
                    .textStyle(.uiLabel)
                    .textSelection(.enabled)
                if let address = addresses.first?.address {
                    Button("주소 복사") { UIPasteboard.general.string = address }
                }
                Text(newsletter == nil ? "이제 카탈로그의 뉴스레터를 구독할 수 있어요." : "새 편지가 이 주소로 오면 피드에 쌓여요.")
                    .textStyle(.uiBody)
            }
        } actions: {
            Button("확인") { dismiss() }
                .buttonStyle(.borderedProminent)
        }
    }

    private func create() {
        request.run {
            try await sync.issueAddress(handle: handle, displayName: String(displayName.prefix(100)))
            if let newsletter {
                try await sync.subscribeNewsletter(newsletter)
            }
            isDone = true
        }
    }
}
