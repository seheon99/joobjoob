import SwiftData
import SwiftUI

extension String {
    fileprivate var providerName: String {
        switch self {
        case "google": "Google"
        case "apple": "Apple"
        default: String(localized: "이메일")
        }
    }
}

/// 내 정보: who is signed in, the personal address, the ways to sign in, and leaving.
struct AccountScreen: View {
    let session: AppSession
    let user: UserSession

    var body: some View {
        NavigationStack {
            DatasetView(sync: user.sync, dataset: .account) {
                AccountList(session: session, user: user)
            }
            .navigationTitle("내 정보")
        }
    }
}

private struct AccountList: View {
    let session: AppSession
    let user: UserSession

    private enum SheetKind: String, Identifiable {
        case signIn, addMethod, address
        var id: String { rawValue }
    }

    @Query private var users: [User]
    @Query private var addresses: [PersonalAddress]
    @State private var methods: [SignInMethod]?
    @State private var methodsFailure: String?
    @State private var sheet: SheetKind?
    @State private var isRenaming = false
    @State private var displayName = ""
    @State private var removing: SignInMethod?
    @State private var isWithdrawing = false
    @State private var isBusy = false
    @State private var feedback: String?

    private var sync: SyncCoordinator { user.sync }
    private var isLinked: Bool { users.first?.isLinked == true }
    private var isDisabled: Bool { isBusy || sync.outage != nil }

    var body: some View {
        List {
            if isLinked, let me = users.first {
                profile(me)
                addressSection
                methodsSection
            } else {
                Section("계정") {
                    VStack(alignment: .leading, spacing: Spacing.space(1)) {
                        Text("게스트")
                            .textStyle(.uiLabel)
                        Text("뉴스레터를 받아보려면 로그인을 해야합니다.")
                            .textStyle(.uiSmall)
                            .foregroundStyle(Color.inkSecondary)
                    }
                    Button("로그인") { sheet = .signIn }
                        .textStyle(.uiLabel)
                        .disabled(isDisabled)
                }
            }
            Section {
                if isLinked {
                    Button("로그아웃") {
                        run { try await session.signOut() }
                    }
                    .textStyle(.uiLabel)
                    .disabled(isDisabled)
                }
                Button(isLinked ? "계정 삭제" : "내 데이터 삭제", role: .destructive) {
                    isWithdrawing = true
                }
                .textStyle(.uiLabel)
                .disabled(isDisabled)
            } footer: {
                VStack(spacing: Spacing.space(2)) {
                    if let feedback {
                        Text(feedback)
                    }
                    LegalLinks()
                }
                .textStyle(.uiSmall)
            }
        }
        .scrollContentBackground(.hidden)
        // Again after anything that changed the stored User, and once the server is back.
        .task(id: "\(isLinked) \(sync.revision) \(sync.outage == nil)") {
            await loadMethods()
        }
        .sheet(item: $sheet) { sheet in
            switch sheet {
            case .signIn:
                SignInSheet(session: session)
            case .addMethod:
                SignInSheet(session: session, purpose: .link(linked: Set((methods ?? []).map(\.provider))))
                    .onDisappear { Task { await loadMethods() } }
            case .address:
                AddressSheet(sync: sync)
            }
        }
        .onChange(of: session.openedLink) {
            if session.openedLink != nil { sheet = nil }
        }
        .alert("보내는 이름", isPresented: $isRenaming) {
            TextField("이름", text: $displayName)
            Button("취소", role: .cancel) {}
            Button("저장") {
                run {
                    try await sync.renameAddress(String(displayName.prefix(100)))
                }
            }
        } message: {
            Text("뉴스레터를 신청할 때 이 이름을 함께 보내요. 비워 두면 이름 없이 보내요.")
        }
        .alert(
            "로그인 해제", isPresented: Binding { removing != nil } set: { if !$0 { removing = nil } },
            presenting: removing
        ) { method in
            Button("취소", role: .cancel) {}
            Button("해제", role: .destructive) {
                run {
                    try await session.removeSignInMethod(method.id)
                    await loadMethods()
                }
            }
        } message: { method in
            Text("\(method.email ?? method.provider.providerName) 로그인을 해제할까요?")
        }
        .alert(isLinked ? "계정 삭제" : "내 데이터 삭제", isPresented: $isWithdrawing) {
            Button("취소", role: .cancel) {}
            Button("삭제", role: .destructive) {
                run { try await session.withdraw() }
            }
        } message: {
            Text(
                isLinked
                    ? "계정을 삭제하면 구독, 소식, 선택 기록과 내 주소가 모두 삭제되고 되돌릴 수 없어요. 삭제할까요?"
                    : "이 기기에서 쓰던 구독, 소식, 선택 기록이 서버에서 모두 삭제되고 되돌릴 수 없어요. 삭제할까요?")
        }
    }

    private func profile(_ me: User) -> some View {
        Section {
            HStack(spacing: Spacing.space(4)) {
                Group {
                    if let initial = me.name?.first {
                        Text(String(initial)).textStyle(.uiHeading)
                    } else {
                        Image(systemName: "person")
                    }
                }
                .foregroundStyle(Color.primaryBrand)
                .frame(width: 56, height: 56)
                .background(Color.primarySoft, in: Circle())
                .accessibilityHidden(true)
                VStack(alignment: .leading) {
                    // Apple ID tokens carry no name.
                    Text(verbatim: me.name ?? String(localized: "내 계정"))
                        .textStyle(.uiHeading)
                    if let provider = me.provider {
                        Text(provider == "email" ? "이메일로 로그인함" : "\(provider.providerName) 계정으로 로그인함")
                            .textStyle(.uiSmall)
                            .foregroundStyle(Color.inkSecondary)
                    }
                }
            }
        }
    }

    private var addressSection: some View {
        Section("뉴스레터 받기") {
            if let address = addresses.first {
                row("이메일 주소", address.address) {
                    Button("복사") {
                        UIPasteboard.general.string = address.address
                        feedback = String(localized: "주소를 복사했어요.")
                    }
                    .buttonStyle(RowButtonStyle())
                }
                row("보내는 이름", address.displayName ?? String(localized: "이름 없음")) {
                    Button("바꾸기") {
                        displayName = address.displayName ?? ""
                        isRenaming = true
                    }
                    .buttonStyle(RowButtonStyle())
                    .disabled(isDisabled)
                    .accessibilityLabel("보내는 이름 바꾸기")
                }
            } else {
                Button("주소 만들기") { sheet = .address }
                    .textStyle(.uiLabel)
                    .disabled(isDisabled)
            }
        }
    }

    private func row(_ label: LocalizedStringKey, _ value: String, @ViewBuilder action: () -> some View) -> some View {
        HStack {
            VStack(alignment: .leading, spacing: Spacing.space(1)) {
                Text(label)
                    .textStyle(.uiSmall)
                    .foregroundStyle(Color.inkMuted)
                Text(verbatim: value)
                    .textStyle(.uiBody)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            action()
        }
    }

    private var methodsSection: some View {
        Section("로그인 방법") {
            ForEach(methods ?? []) { method in
                HStack {
                    Text(verbatim: method.email ?? String(localized: "\(method.provider.providerName) 계정"))
                        .textStyle(.uiBody)
                        .frame(maxWidth: .infinity, alignment: .leading)
                    if (methods?.count ?? 0) > 1 {
                        Button("해제") { removing = method }
                            .buttonStyle(RowButtonStyle())
                            .disabled(isDisabled)
                    }
                }
            }
            if let methodsFailure {
                Text(methodsFailure)
                    .textStyle(.uiSmall)
                    .foregroundStyle(Color.negative)
            }
            if methods != nil {
                Button("로그인 방법 추가") { sheet = .addMethod }
                    .textStyle(.uiLabel)
                    .disabled(isDisabled)
            }
        }
    }

    private func loadMethods() async {
        guard isLinked else { return }
        do {
            methods = try await session.signInMethods()
            methodsFailure = nil
        } catch {
            methodsFailure = error.localizedDescription
        }
    }

    private func run(_ action: @escaping () async throws -> Void) {
        isBusy = true
        feedback = nil
        Task {
            do {
                try await action()
            } catch {
                feedback = error.localizedDescription
            }
            isBusy = false
        }
    }
}
