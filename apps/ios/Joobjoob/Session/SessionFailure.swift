import Foundation

enum SocialProvider: String, CaseIterable {
    case google, apple
}

/// What a sign-in mail lets the user show: its link's token, or its code with the address it went to.
enum EmailProof: Equatable {
    case link(String)
    case code(email: String, code: String)
}

/// What a sign-in link will do, to ask the user before doing it.
struct SignInLinkPreview: Equatable {
    var email: String
    /// Adds the address to the Account User who asked for the mail, rather than signing in.
    var isForLinking: Bool
}

/// Why something the user asked of `AppSession` didn't happen, worded for them.
struct SessionFailure: LocalizedError, Equatable {
    /// What was being done, for when the API says nothing better.
    enum Operation {
        case signIn, signOut, withdraw, sendMail, preview, link, unlink

        var message: String {
            switch self {
            case .signIn: String(localized: "로그인하지 못했어요.")
            case .signOut: String(localized: "로그아웃하지 못했어요.")
            case .withdraw: String(localized: "삭제하지 못했어요.")
            case .sendMail: String(localized: "로그인 메일을 보내지 못했어요.")
            case .preview: String(localized: "로그인 링크를 확인하지 못했어요.")
            case .link: String(localized: "연결하지 못했어요.")
            case .unlink: String(localized: "해제하지 못했어요.")
            }
        }
    }

    let message: String

    var errorDescription: String? { message }

    init(_ message: String) {
        self.message = message
    }

    init(_ operation: Operation, because error: any Error) {
        if let failure = error as? SessionFailure {
            self = failure
            return
        }
        let answer = cause(of: error) as? HTTPFailure
        // A 401's detail, and most of sign-in's, are the API's English: these are worded here, as the web does.
        let detail: String? =
            switch operation {
            case .sendMail, .preview, .link, .unlink: answer?.status == 401 ? nil : answer?.detail
            case .signIn where answer?.status == 409:
                String(localized: "이미 로그인되어 있어요. 로그아웃한 뒤 다시 시도해 주세요.")
            case .signIn where answer?.status == 400 || answer?.status == 410: answer?.detail
            case .signIn, .signOut, .withdraw: nil
            }
        self.init(detail ?? operation.message)
    }
}
