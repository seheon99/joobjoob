import Foundation

/// What the build configures, from `Config/App.xcconfig` by way of the Info.plist.
struct AppConfiguration {
    /// Nil until the build is given `API_BASE_URL`.
    let apiBaseURL: URL?
    /// Nil until the build is given `GOOGLE_IOS_CLIENT_ID`; Google sign-in is offered only with one.
    let googleClientID: String?
    /// The web's host, whose sign-in links open the app.
    let webDomain: String?

    init(info: [String: Any] = Bundle.main.infoDictionary ?? [:]) {
        let url = (info["APIBaseURL"] as? String).flatMap(URL.init(string:))
        apiBaseURL = url?.host() == nil ? nil : url
        func text(_ key: String) -> String? { (info[key] as? String).flatMap { $0.isEmpty ? nil : $0 } }
        googleClientID = text("GIDClientID")
        webDomain = text("WebDomain")
    }
}
