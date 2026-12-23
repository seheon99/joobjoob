import AuthenticationServices
import GoogleSignIn
import SwiftUI

// What Apple and Google are asked for: an ID token carrying the API's nonce. Each returns nil when the user cancels.

@MainActor
func appleIDToken(nonce: String, from controller: AuthorizationController) async throws -> String? {
    let request = ASAuthorizationAppleIDProvider().createRequest()
    request.nonce = nonce
    do {
        guard case .appleID(let credential) = try await controller.performRequest(request),
            let token = credential.identityToken.flatMap({ String(data: $0, encoding: .utf8) })
        else { throw NoIDToken() }
        return token
    } catch let error as ASAuthorizationError where error.code == .canceled {
        return nil
    }
}

/// Needs `GIDClientID` in the Info.plist, so offer it only when `AppConfiguration.googleClientID` is set.
@MainActor
func googleIDToken(nonce: String) async throws -> String? {
    let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        .first { $0.activationState == .foregroundActive }
    var presenter = scene?.keyWindow?.rootViewController
    while let presented = presenter?.presentedViewController {
        presenter = presented
    }
    guard let presenter else { throw NoIDToken() }
    do {
        let result = try await GIDSignIn.sharedInstance.signIn(
            withPresenting: presenter, hint: nil, additionalScopes: nil, nonce: nonce)
        // The API's session is the only one kept: the next sign-in asks which account again.
        GIDSignIn.sharedInstance.signOut()
        guard let token = result.user.idToken?.tokenString else { throw NoIDToken() }
        return token
    } catch let error as GIDSignInError where error.code == .canceled {
        return nil
    }
}

private struct NoIDToken: Error {}
