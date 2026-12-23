import SwiftData
import SwiftUI

/// The mail domain of personal addresses, as apps/web has it.
private let mailDomain = "joobjoob.seheon.kr"

/// What may be typed as the front part of a handle.
func handleFront(_ text: String) -> String {
    String(text.lowercased().filter { $0.isASCII && ($0.isLetter || $0.isNumber) }.prefix(20))
}

/// Making the personal address: pick a name and an ID, confirm it, since it can't be changed, then create it, and
/// subscribe to `newsletter` in the same go when there is one.
struct AddressSheet: View {
    let sync: SyncCoordinator
    var newsletter: String?

    @Environment(\.dismiss) private var dismiss
    @Query private var addresses: [PersonalAddress]
    @State private var displayName = ""
    @State private var front = ""
    @State private var backs: [String] = []
    @State private var pick = 0
    /// Asks for a fresh set of back parts once every offered one has been shown.
    @State private var round = 0
    @State private var isConfirming = false
    @State private var isDone = false
    @State private var isBusy = false
    @State private var failure: String?

    private var address: String? {
        guard front.count >= 3, backs.indices.contains(pick) else { return nil }
        return "\(front)-\(backs[pick])@\(mailDomain)"
    }

    private var createLabel: LocalizedStringKey { newsletter == nil ? "주소 만들기" : "주소 만들고 구독하기" }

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
                TextField("영문 소문자, 숫자 3~20자", text: $front)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .keyboardType(.asciiCapable)
                    .accessibilityLabel("아이디")
                    .onChange(of: front) { front = handleFront(front) }
            }
            Section {
                if let address {
                    Text(verbatim: address)
                        .textStyle(.uiLabel)
                    Button("다른 주소로 바꾸기") {
                        if pick + 1 < backs.count { pick += 1 } else { round += 1 }
                    }
                } else {
                    Text("아이디를 입력하면 주소를 만들어 드려요")
                        .textStyle(.uiSmall)
                        .foregroundStyle(Color.inkMuted)
                }
            } footer: {
                if let failure {
                    Text(failure).foregroundStyle(Color.negative)
                }
            }
            Button(createLabel) { isConfirming = true }
                .disabled(address == nil || isBusy || sync.outage != nil)
        }
        .task(id: "\(front) \(round)") {
            backs = []
            pick = 0
            guard front.count >= 3, (try? await Task.sleep(for: .milliseconds(300))) != nil else { return }
            do {
                let options = try await sync.addressOptions(front: front)
                backs = options.backs
                if displayName.isEmpty { displayName = options.displayName ?? "" }
                failure = nil
            } catch {
                if !Task.isCancelled { failure = error.localizedDescription }
            }
        }
        .alert("메일 주소 확인", isPresented: $isConfirming) {
            Button("취소", role: .cancel) {}
            Button(createLabel, action: create)
        } message: {
            Text("\(address ?? "") 주소로 만들까요? 주소를 한 번 만든 뒤에는 바꿀 수 없어요.")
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
                Text(newsletter == nil ? "이제 카탈로그의 뉴스레터를 구독할 수 있어요." : "새 편지가 이 주소로 오면 받은 항목에 쌓여요.")
                    .textStyle(.uiBody)
            }
        } actions: {
            Button("확인") { dismiss() }
                .buttonStyle(.borderedProminent)
        }
    }

    private func create() {
        guard backs.indices.contains(pick) else { return }
        isBusy = true
        failure = nil
        let back = backs[pick]
        Task {
            do {
                try await sync.issueAddress(
                    front: front, back: back, displayName: String(displayName.prefix(100)))
                if let newsletter {
                    try await sync.subscribeNewsletter(newsletter)
                }
                isDone = true
            } catch {
                failure = error.localizedDescription
            }
            isBusy = false
        }
    }
}
