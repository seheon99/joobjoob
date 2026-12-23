import Foundation

/// What the build configures, from `Config/App.xcconfig` by way of the Info.plist.
struct AppConfiguration {
    /// Nil until the build is given `API_BASE_URL`.
    let apiBaseURL: URL?

    init(info: [String: Any] = Bundle.main.infoDictionary ?? [:]) {
        let url = (info["APIBaseURL"] as? String).flatMap(URL.init(string:))
        apiBaseURL = url?.host() == nil ? nil : url
    }
}
