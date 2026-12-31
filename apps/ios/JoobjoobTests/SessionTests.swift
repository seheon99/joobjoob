import Foundation
import SwiftData
import Testing

@testable import Joobjoob

@MainActor
struct SessionTests {
    @Test func aFirstLaunchOpensAsAGuest() async {
        let app = SessionHarness()

        await app.session.start()
        await app.settle()

        #expect(app.user?.userID == guestID)
        #expect(app.credentials.credential == Credential(token: "guest-token", userID: guestID, serverUserID: 1))
        #expect(app.storedUsers == [guestID.uuidString])
        #expect(app.server.count("GET /v1/feed") == 1)
        #expect(app.server.count("GET /v1/library") == 1)
    }

    @Test func aFirstLaunchThatCannotReachTheAPITriesAgainOnTheNextForeground() async {
        let app = SessionHarness()
        app.server["POST /v1/guest-tokens"] = .status(503)

        await app.session.start()
        guard case .failedToStart = app.session.phase else {
            Issue.record("\(app.session.phase)")
            return
        }
        app.server["POST /v1/guest-tokens"] = token("guest-token", status: 201)
        await app.session.foreground()

        #expect(app.user?.userID == guestID)
    }

    @Test func aGuestCanStartAgainAfterSigningOut() async throws {
        let app = SessionHarness(signedIn: Credential(token: "account-token", userID: accountID))
        app.server["POST /v1/logout"] = .status(204)
        await app.session.start()
        await app.settle()
        try await app.session.signOut()

        try await app.session.continueAsGuest()

        #expect(app.user?.userID == guestID)
        #expect(app.credentials.credential?.token == "guest-token")
    }

    @Test func aKeptTokenRestoresTheSessionWhileOffline() async {
        let app = SessionHarness(signedIn: Credential(token: "kept", userID: accountID))
        app.path.isOnline = false

        await app.session.start()

        #expect(app.user?.userID == accountID)
        #expect(app.server.requests == ["GET /v1/me"])
    }

    @Test func a401ReturnsToSignInAndDeletesTheStore() async {
        let app = SessionHarness(signedIn: Credential(token: "expired", userID: accountID))
        app.server["GET /v1/library"] = .status(401)

        await app.session.start()
        await app.wait { app.isSignedOut && app.storedUsers.isEmpty }

        #expect(app.isSignedOut)
        #expect(app.credentials.credential == nil)
        #expect(app.storedUsers.isEmpty)
    }

    @Test func anEndedPreResetSessionStartsAgainAsANewGuest() async {
        let app = SessionHarness(signedIn: Credential(token: "old-token", userID: accountID))
        app.server.replies["GET /v1/me"] = [.status(401), me(guestID)]

        await app.session.start()
        await app.settle()

        #expect(app.user?.userID == guestID)
        #expect(app.credentials.credential?.token == "guest-token")
        #expect(app.storedUsers == [guestID.uuidString])
    }

    @Test(arguments: [SocialProvider.apple, .google])
    func signingInReplacesTheGuestTokenTheNonceWasMadeFor(provider: SocialProvider) async throws {
        let app = SessionHarness()
        app.server["POST /v1/sign-in-nonces"] = Reply(status: 201, json: #"{"nonce":"n-1"}"#)
        app.server["POST /v1/sessions/\(provider.rawValue)"] = token("account-token")
        await app.session.start()
        await app.settle()
        app.server["GET /v1/me"] = me(accountID, linked: true)

        #expect(try await app.session.signInNonce() == "n-1")
        try await app.session.signIn(with: provider, idToken: "id-token")
        await app.settle()

        #expect(app.server.count("POST /v1/guest-tokens") == 1)
        #expect(app.server.authorization["POST /v1/sessions/\(provider.rawValue)"] == "Bearer guest-token")
        #expect(app.server.bodies["POST /v1/sessions/\(provider.rawValue)"]?.first?.contains("id-token") == true)
        #expect(app.credentials.credential == Credential(token: "account-token", userID: accountID, serverUserID: 2))
        #expect(app.user?.userID == accountID)
    }

    @Test func switchingAccountsDeletesTheGuestsStore() async throws {
        let app = SessionHarness()
        app.server["POST /v1/sessions/apple"] = token("account-token")
        await app.session.start()
        await app.settle()
        app.server["GET /v1/me"] = me(accountID, linked: true)

        try await app.session.signIn(with: .apple, idToken: "id-token")
        await app.settle()

        #expect(app.user?.userID == accountID)
        #expect(app.storedUsers == [accountID.uuidString])
    }

    @Test func aRefusedSignInKeepsTheGuestSession() async throws {
        let app = SessionHarness(signedIn: Credential(token: "guest-token", userID: guestID))
        app.server["POST /v1/sessions/apple"] = .status(401)
        await app.session.start()
        await app.settle()

        await #expect(throws: SessionFailure("로그인하지 못했어요.")) {
            try await app.session.signIn(with: .apple, idToken: "bad")
        }

        // The API still knows the token, so the 401 was about the ID token.
        #expect(app.user?.userID == guestID)
        #expect(app.credentials.credential?.token == "guest-token")
    }

    @Test func signingOutRevokesTheTokenAndDeletesTheStore() async throws {
        let app = SessionHarness(signedIn: Credential(token: "account-token", userID: accountID))
        app.server["POST /v1/logout"] = .status(204)
        await app.session.start()
        await app.settle()
        weak var store = app.user?.store

        try await app.session.signOut()

        // Let go of before its file was deleted.
        #expect(store == nil)

        #expect(app.server.authorization["POST /v1/logout"] == "Bearer account-token")
        #expect(app.isSignedOut)
        #expect(app.credentials.credential == nil)
        #expect(app.storedUsers.isEmpty)
    }

    @Test func signingOutKeepsTheSessionWhenTheAPICannotBeReached() async throws {
        let app = SessionHarness(signedIn: Credential(token: "account-token", userID: accountID))
        app.server["POST /v1/logout"] = .status(503)
        await app.session.start()
        await app.settle()

        await #expect(throws: SessionFailure("로그아웃하지 못했어요.")) { try await app.session.signOut() }

        #expect(app.user?.userID == accountID)
        #expect(app.storedUsers == [accountID.uuidString])
    }

    @Test func withdrawingDeletesTheUsersStore() async throws {
        let app = SessionHarness(signedIn: Credential(token: "account-token", userID: accountID))
        app.server["DELETE /v1/me"] = .status(204)
        await app.session.start()
        await app.settle()

        try await app.session.withdraw()

        #expect(app.isSignedOut)
        #expect(app.credentials.credential == nil)
        #expect(app.storedUsers.isEmpty)
    }

    @Test func aTokenKeptWithoutItsUserIsAskedAboutOnTheNextLaunchOrForeground() async {
        let app = SessionHarness(signedIn: Credential(token: "account-token"))
        app.server["GET /v1/me"] = .status(503)

        await app.session.start()
        guard case .failedToStart = app.session.phase else {
            Issue.record("\(app.session.phase)")
            return
        }
        app.server["GET /v1/me"] = me(accountID, linked: true)
        await app.session.foreground()

        #expect(app.user?.userID == accountID)
        #expect(app.credentials.credential == Credential(token: "account-token", userID: accountID, serverUserID: 2))
    }

    @Test func theMailedCodeSignsIn() async throws {
        let app = SessionHarness()
        app.server["POST /v1/sign-in-emails"] = .status(204)
        app.server["POST /v1/sessions/email"] = token("account-token")
        await app.session.start()
        await app.settle()
        app.server["GET /v1/me"] = me(accountID, linked: true)

        try await app.session.sendSignInMail(to: "me@example.com")
        try await app.session.signIn(with: .code(email: "me@example.com", code: "012345"))
        await app.settle()

        #expect(app.server.authorization["POST /v1/sign-in-emails"] == "Bearer guest-token")
        #expect(app.server.authorization["POST /v1/sessions/email"] == "Bearer guest-token")
        #expect(app.server.bodies["POST /v1/sessions/email"]?.first?.contains("012345") == true)
        #expect(app.user?.userID == accountID)
    }

    @Test func aRefusedMailSaysWhy() async throws {
        let app = SessionHarness()
        app.server["POST /v1/sign-in-emails"] = problem(429, "잠시 후 다시 시도해 주세요.")
        await app.session.start()

        await #expect(throws: SessionFailure("잠시 후 다시 시도해 주세요.")) {
            try await app.session.sendSignInMail(to: "me@example.com")
        }
    }

    @Test func mailThatCannotBeSentIsNotAnOutage() async throws {
        let app = SessionHarness(signedIn: Credential(token: "account-token", userID: accountID))
        app.server["POST /v1/sign-in-emails"] = problem(503, "지금은 보낼 수 없어요.")
        await app.session.start()
        await app.settle()

        await #expect(throws: SessionFailure("지금은 보낼 수 없어요.")) {
            try await app.session.sendSignInMail(to: "me@example.com")
        }

        #expect(app.user?.sync.outage == nil)
    }

    @Test func anOpenedSignInLinkWaitsToBeConfirmed() async throws {
        let app = SessionHarness()
        app.server["POST /v1/sign-in-emails/preview"] = .ok(#"{"email":"me@example.com","purpose":"SIGN_IN"}"#)
        app.server["POST /v1/sessions/email"] = token("account-token")
        await app.session.start()
        await app.settle()
        app.server["GET /v1/me"] = me(accountID, linked: true)

        let url = URL(string: "https://joobjoob.seheon.kr/sign-in/email#token=abc_-123")!
        #expect(app.session.open(url, webDomain: "joobjoob.seheon.kr"))
        #expect(app.session.openedLink == "abc_-123")
        let preview = try await app.session.preview(linkToken: "abc_-123")

        #expect(preview == SignInLinkPreview(email: "me@example.com", isForLinking: false))
        #expect(app.server.count("POST /v1/sessions/email") == 0)
        try await app.session.signIn(with: .link("abc_-123"))
        #expect(app.user?.userID == accountID)
    }

    @Test(arguments: [
        "https://other.example/sign-in/email#token=abc",
        "https://joobjoob.seheon.kr/sign-in/email?token=abc",
        "https://joobjoob.seheon.kr/sign-in/email#token=",
        "https://joobjoob.seheon.kr/account#token=abc",
        "com.googleusercontent.apps.1-a:/oauth2callback",
    ])
    func otherLinksAreLeftAlone(url: String) {
        let app = SessionHarness()

        #expect(!app.session.open(URL(string: url)!, webDomain: "joobjoob.seheon.kr"))
        #expect(app.session.openedLink == nil)
    }

    @Test func linkingAndUnlinkingChangeTheStoredSignInMethods() async throws {
        let app = SessionHarness(signedIn: Credential(token: "account-token", userID: accountID))
        let email = #"{"id":"\#(guestID.uuidString)","provider":"email","email":"me@example.com"}"#
        let google = #"{"id":"\#(articleID(3).uuidString)","provider":"google","name":"Seo"}"#
        app.server["GET /v1/me"] = me(accountID, linked: true)
        app.server["GET /v1/address"] = .status(404)
        app.server["GET /v1/identities"] = .ok(#"{"identities":[\#(email)]}"#)
        app.server["POST /v1/identities/social/google"] = .status(204)
        app.server["DELETE /v1/identities/\(guestID.uuidString)"] = .status(204)
        await app.session.start()
        await app.settle()
        func stored() throws -> [SignInProvider] {
            let context = try #require(app.user?.store.mainContext)
            return try context.fetch(FetchDescriptor<SignInMethod>(sortBy: [SortDescriptor(\.position)])).map(\.provider)
        }
        #expect(try stored() == [.email])

        // The server doesn't answer a link with what it added.
        app.server["GET /v1/identities"] = .ok(#"{"identities":[\#(email),\#(google)]}"#)
        try await app.session.link(.google, idToken: "id-token")
        #expect(try stored() == [.email, .google])

        app.server["GET /v1/me"] = .ok(#"{"id":2,"linked":true,"provider":"google"}"#)
        try await app.session.removeSignInMethod(guestID)
        await app.user?.sync.foreground()
        await app.settle()

        // 내 정보 shows the changes without another sync.
        #expect(try stored() == [.google])
        #expect(app.server.count("GET /v1/identities") == 2)
        let user = try app.user?.store.mainContext.fetch(FetchDescriptor<User>())
        #expect(user?.map(\.provider) == [.google])
    }

    @Test func aLinkRefusedForItsIDTokenKeepsTheSession() async throws {
        let app = SessionHarness(signedIn: Credential(token: "account-token", userID: accountID))
        app.server["GET /v1/me"] = me(accountID, linked: true)
        app.server["POST /v1/identities/social/apple"] = problem(401, "Invalid ID token")
        await app.session.start()
        await app.settle()

        await #expect(throws: SessionFailure("연결하지 못했어요.")) {
            try await app.session.link(.apple, idToken: "bad")
        }

        #expect(app.user?.userID == accountID)
    }
}
