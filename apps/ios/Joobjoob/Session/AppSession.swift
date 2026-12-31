import Foundation
import Observation
import OpenAPIRuntime
import OpenAPIURLSession
import SwiftData

/// One signed-in user, Guest or Account: what their screens read and write. A new one replaces it on every sign-in.
@MainActor
final class UserSession: Identifiable {
    let userID: UUID
    /// For `.modelContainer` and `@Query`.
    let store: ModelContainer
    let sync: SyncCoordinator
    let feed: FeedSession
    let library: LibrarySession

    init(userID: UUID, store: ModelContainer, sync: SyncCoordinator) {
        self.userID = userID
        self.store = store
        self.sync = sync
        feed = FeedSession(sync: sync)
        library = LibrarySession(sync: sync)
    }
}

/// Who the app is signed in as. It keeps the token, makes each user's `UserSession`, and deletes their store when
/// they leave. Make one per process.
@MainActor
@Observable
final class AppSession {
    enum Phase {
        case starting
        /// The token, or the user behind it, couldn't be had; `foreground()` tries again.
        case failedToStart
        /// Signed out while the app was open. The next launch starts as a guest.
        case signedOut
        case signedIn(UserSession)
    }

    /// Absent until the first launch, then whether its Onboarding is still to be finished.
    private static let isOnboardingKey = "isOnboarding"

    private(set) var phase = Phase.starting
    /// The token of a sign-in link the app was opened with, waiting for the user to confirm it.
    private(set) var openedLink: String?

    /// The first launch's, until it is finished.
    private(set) var onboarding: Onboarding?

    @ObservationIgnored private let baseURL: URL
    @ObservationIgnored private let credentials: any CredentialStore
    @ObservationIgnored private let stores: UserStores
    @ObservationIgnored private let defaults: UserDefaults
    @ObservationIgnored private let transport: any ClientTransport
    @ObservationIgnored private let pathMonitor: () -> any PathMonitor
    @ObservationIgnored private let clock: any SyncClock
    @ObservationIgnored private var hasStarted = false
    @ObservationIgnored private var isOpening = false
    /// A sign-in, sign-out or withdrawal is under way: it settles what a 401 means when it ends.
    @ObservationIgnored private var isChanging = false
    /// A guest token the API has made that isn't the session's yet.
    @ObservationIgnored private var guestToken: String?

    init(
        baseURL: URL, credentials: any CredentialStore = KeychainCredentials(), stores: UserStores = UserStores(),
        defaults: UserDefaults = .standard, transport: any ClientTransport = URLSessionTransport(),
        pathMonitor: @escaping () -> any PathMonitor = { NetworkPathMonitor() }, clock: any SyncClock = SystemClock()
    ) {
        self.baseURL = baseURL
        self.credentials = credentials
        self.stores = stores
        self.defaults = defaults
        self.transport = transport
        self.pathMonitor = pathMonitor
        self.clock = clock
    }

    /// Call once, at launch.
    func start() async {
        guard !hasStarted else { return }
        hasStarted = true
        await open()
    }

    /// Call when the app comes to the foreground.
    func foreground() async {
        switch phase {
        case .signedIn(let user): user.sync.foreground()
        case .failedToStart: await open()
        case .starting, .signedOut: break
        }
    }

    /// It never shows again.
    func finishOnboarding() {
        defaults.set(false, forKey: Self.isOnboardingKey)
        onboarding = nil
    }

    func continueAsGuest() async throws {
        guard case .signedOut = phase else { return }
        try await change(failure: .signIn) {
            try await adopt(try await pendingGuestToken())
        }
    }

    /// The nonce to put in the request to Apple or Google, whose ID token `signIn(with:idToken:)` then takes.
    func signInNonce() async throws -> String {
        try await change(failure: .signIn) {
            try await signing { try await $0.sessionIssueSignInNonce().created.body.json.nonce }
        }
    }

    func signIn(with provider: SocialProvider, idToken: String) async throws {
        try await change(failure: .signIn) {
            let token = try await signing {
                try await $0.sessionSignIn(path: .init(provider: provider.rawValue), body: .json(.init(idToken: idToken)))
                    .ok.body.json.token
            }
            try await adoptAccount(token)
        }
    }

    /// Mails a link and code: they sign a Guest User in, and add the address to an Account User's account.
    func sendSignInMail(to email: String) async throws {
        try await change(failure: .sendMail) {
            try await signing { _ = try await $0.emailSignInSend(body: .json(.init(email: email))).noContent }
        }
    }

    func signIn(with proof: EmailProof) async throws {
        try await change(failure: .signIn) {
            let token = try await signing {
                try await $0.emailSignInSignIn(body: .json(.init(proof))).ok.body.json.token
            }
            try await adoptAccount(token)
            openedLink = nil
        }
    }

    /// Takes a Universal Link; false when it isn't a sign-in link.
    func open(_ url: URL, webDomain: String?) -> Bool {
        guard let parts = URLComponents(url: url, resolvingAgainstBaseURL: false), parts.scheme == "https",
            parts.host == webDomain, parts.path == "/sign-in/email"
        else { return false }
        // The token is in the fragment, written as a query is.
        var fragment = URLComponents()
        fragment.percentEncodedQuery = parts.percentEncodedFragment
        guard let token = fragment.queryItems?.first(where: { $0.name == "token" })?.value, !token.isEmpty else {
            return false
        }
        openedLink = token
        return true
    }

    func dismissLink() {
        openedLink = nil
    }

    /// Whose link this is and what it will do, without using it.
    func preview(linkToken: String) async throws -> SignInLinkPreview {
        do {
            let link = try await signing {
                try await $0.emailSignInPreview(body: .json(.init(linkToken: linkToken))).ok.body.json
            }
            return SignInLinkPreview(email: link.email, isForLinking: link.purpose == .link)
        } catch {
            throw SessionFailure(.preview, because: error)
        }
    }

    /// Adds a Google or Apple account, with an ID token made for `signInNonce()`'s nonce.
    func link(_ provider: SocialProvider, idToken: String) async throws {
        try await changingMethods(failure: .link) {
            _ = try await $0.identityAdd(
                path: .init(provider: provider.rawValue), body: .json(.init(idToken: idToken))
            ).noContent
        } stored: {
            try await self.listedMethods($0)
        }
    }

    /// Adds the address `sendSignInMail(to:)` mailed.
    func linkEmail(with proof: EmailProof) async throws {
        try await changingMethods(failure: .link) {
            _ = try await $0.identityAddEmail(body: .json(.init(proof))).noContent
        } stored: {
            try await self.listedMethods($0)
        }
        openedLink = nil
    }

    func removeSignInMethod(_ id: UUID) async throws {
        try await changingMethods(failure: .unlink) {
            _ = try await $0.identityRemove(path: .init(id: id.uuidString)).noContent
        } stored: { _ in
            { context in
                for method in try context.fetch(FetchDescriptor<SignInMethod>()) where method.id == id {
                    context.delete(method)
                }
            }
        }
    }

    /// The server doesn't answer a link with the method it added, so they are asked for again.
    private func listedMethods(_ client: Client) async throws -> ApplySnapshot {
        try storingSignInMethods(try await client.identityList().ok.body.json.identities)
    }

    /// `stored` is the change to make to the store once `request` has succeeded. Failing that, or the read it takes,
    /// the next launch's sync shows it.
    private func changingMethods(
        failure: SessionFailure.Operation, _ request: (Client) async throws -> Void,
        stored: (Client) async throws -> ApplySnapshot
    ) async throws {
        guard case .signedIn(let user) = phase else { throw SessionFailure(failure.message) }
        try await change(failure: failure) {
            try await signing(request)
            if let edit = try? await stored(user.sync.client) {
                try? user.sync.update(.account, edit)
            }
            // The stored User names a provider, which this may have changed.
            if let me = try? await user.sync.client.sessionMe().ok.body.json {
                try? user.sync.update(.account) { context in
                    let stored = try context.fetch(FetchDescriptor<User>()).first
                    stored?.provider = me.provider.map(SignInProvider.init(server:))
                    stored?.name = me.name
                }
            }
        }
    }

    /// An Account User only: a Guest User has no way back in.
    func signOut() async throws {
        guard case .signedIn(let user) = phase else { return }
        try await change(failure: .signOut) {
            // A Decision just made reaches the server before the token is revoked.
            await user.feed.settled()
            try await endingIfSignedOut { _ = try await user.sync.client.sessionLogout().noContent }
        }
    }

    /// Withdrawal, or for a Guest User deleting their data.
    func withdraw() async throws {
        guard case .signedIn(let user) = phase else { return }
        try await change(failure: .withdraw) {
            try await endingIfSignedOut { _ = try await user.sync.client.sessionWithdraw().noContent }
        }
    }

    private func endingIfSignedOut(_ request: () async throws -> Void) async throws {
        do {
            try await request()
        } catch where (cause(of: error) as? HTTPFailure)?.status == 401 {
            // Already signed out there.
        }
        await end()
    }

    /// Runs one change of who is signed in at a time, and words its failure for the screen.
    private func change<Value>(failure: SessionFailure.Operation, _ work: () async throws -> Value) async throws
        -> Value
    {
        guard !isChanging else { throw SessionFailure(failure.message) }
        isChanging = true
        let result: Result<Value, any Error>
        do {
            result = .success(try await work())
        } catch {
            result = .failure(SessionFailure(failure, because: error))
        }
        isChanging = false
        await signedOutByServer()
        return try result.get()
    }

    /// The guest token made for the first launch, or for signing in from the signed-out screen.
    private func pendingGuestToken() async throws -> String {
        if let guestToken { return guestToken }
        let token = try await client().sessionIssueGuestToken().created.body.json.token
        guestToken = token
        return token
    }

    /// A client bearing what a sign-in is bound to: the session's token, or else the pending guest's.
    private func signingClient() async throws -> Client {
        guard case .signedIn(let user) = phase else { return client(token: try await pendingGuestToken()) }
        // A sign-in revokes the token, so a Decision just made has to reach the server first.
        await user.feed.settled()
        return user.sync.client
    }

    private func signing<Value>(_ request: (Client) async throws -> Value) async throws -> Value {
        let client = try await signingClient()
        do {
            return try await request(client)
        } catch where (cause(of: error) as? HTTPFailure)?.status == 401 {
            // Either the ID token or the bearer. Asking who the bearer is tells: a 401 to that ends the session.
            if case .signedIn(let user) = phase {
                _ = try? await user.sync.client.sessionMe()
            } else {
                guestToken = nil
            }
            throw error
        }
    }

    private var userID: UUID? {
        if case .signedIn(let user) = phase { user.userID } else { nil }
    }

    /// A Guest User who signs in to a new account stays the same user.
    private func adoptAccount(_ token: String) async throws {
        let guest = userID
        let accepted = try await adopt(token)
        // The API may have taken the token back already.
        guard accepted else { return }
        onboarding?.signedIn(isExistingAccount: guest != nil && userID != nil && userID != guest)
    }

    /// The token the server answered with is kept before anything else can fail: it has revoked the one sent for it.
    @discardableResult
    private func adopt(_ token: String) async throws -> Bool {
        try credentials.save(Credential(token: token))
        guestToken = nil
        await close()
        return await open()
    }

    /// Whose session to open. Without one, as on the first launch, the user starts as a Guest User.
    private func keptOrGuestCredential() async throws -> Credential {
        let kept = try credentials.load()
        if defaults.object(forKey: Self.isOnboardingKey) == nil {
            defaults.set(kept == nil, forKey: Self.isOnboardingKey)
        }
        if onboarding == nil, defaults.bool(forKey: Self.isOnboardingKey) { onboarding = Onboarding() }
        if let kept { return kept }
        let guest = Credential(token: try await pendingGuestToken())
        try credentials.save(guest)
        guestToken = nil
        return guest
    }

    /// Makes the kept token's session. A token that was kept without its user needs the API to say whose it is.
    private func open() async -> Bool {
        guard !isOpening else { return false }
        isOpening = true
        defer { isOpening = false }
        phase = .starting
        var recoveredOldSession = false
        do {
            var credential = try await keptOrGuestCredential()
            let answer: Components.Schemas.Me
            do {
                answer = try await client(token: credential.token).sessionMe().ok.body.json
            } catch where (cause(of: error) as? HTTPFailure)?.status == 401 {
                // The UUID-era session ended at the #217 reset. Clear its local snapshot and
                // continue with a fresh Guest User so an installed app can recover in place.
                guard credential.userID != nil, credential.serverUserID == nil else {
                    try credentials.clear()
                    try stores.deleteAll()
                    phase = .signedOut
                    return false
                }
                recoveredOldSession = true
                try credentials.clear()
                try stores.deleteAll()
                let token = try await pendingGuestToken()
                credential = Credential(token: token)
                try credentials.save(credential)
                answer = try await client(token: token).sessionMe().ok.body.json
            }
            let userID = credential.userID ?? UserIdentifier.localID(answer.id)
            credential.userID = userID
            credential.serverUserID = answer.id
            try credentials.save(credential)
            try stores.deleteAll(except: userID)
            let store = try stores.container(for: userID)
            let sync = SyncCoordinator(
                baseURL: baseURL, token: credential.token, store: store, transport: transport,
                pathMonitor: pathMonitor(), clock: clock)
            let user = UserSession(userID: userID, store: store, sync: sync)
            phase = .signedIn(user)
            watch(sync)
            sync.start()
            return !recoveredOldSession
        } catch {
            phase = .failedToStart
            return false
        }
    }

    /// Returns to sign-in when the server answers this session's token with 401.
    private func watch(_ sync: SyncCoordinator) {
        withObservationTracking {
            _ = sync.isSignedOut
        } onChange: { [weak self] in
            Task { @MainActor in await self?.signedOutByServer() }
        }
    }

    private func signedOutByServer() async {
        guard !isChanging, case .signedIn(let user) = phase, user.sync.isSignedOut else { return }
        await end()
    }

    /// Forgets the token and deletes the user's store.
    private func end() async {
        try? credentials.clear()
        // A guest who goes on from here chooses again.
        if onboarding != nil { onboarding = Onboarding() }
        await close()
        await signOutHere()
    }

    private func signOutHere() async {
        try? stores.deleteAll()
        phase = .signedOut
    }

    /// Stops the current user's syncing and lets go of their store, so that it can be deleted.
    private func close() async {
        weak var store: ModelContainer?
        if case .signedIn(let user) = phase {
            user.sync.stop()
            await user.sync.settled()
            store = user.store
        }
        phase = .starting
        // The screens drop their hold on the next update.
        for _ in 0..<50 where store != nil {
            try? await Task.sleep(for: .milliseconds(10))
        }
    }

    /// For requests no `SyncCoordinator` makes. Anything but success is thrown, as `SyncCoordinator.client` does.
    private func client(token: String? = nil) -> Client {
        APIClient.make(
            baseURL: baseURL, transport: transport,
            middlewares: (token.map { [BearerMiddleware(token: $0)] } ?? []) + [FailingStatusMiddleware()])
    }
}

extension Components.Schemas.EmailProofRequest {
    fileprivate init(_ proof: EmailProof) {
        switch proof {
        case .link(let token): self.init(linkToken: token)
        case .code(let email, let code): self.init(code: code, email: email)
        }
    }
}
