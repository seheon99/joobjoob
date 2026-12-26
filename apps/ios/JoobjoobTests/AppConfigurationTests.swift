import Foundation
import Testing

@testable import Joobjoob

struct AppConfigurationTests {
    @Test func readsTheAPIBaseURLTheBuildWroteIntoTheInfoPlist() {
        let configuration = AppConfiguration(info: ["APIBaseURL": "https://api.test"])

        #expect(configuration.apiBaseURL == URL(string: "https://api.test"))
    }

    @Test(arguments: ["", "api.test"])
    func hasNoAPIBaseURLUntilTheBuildSetsAUsableOne(value: String) {
        #expect(AppConfiguration(info: ["APIBaseURL": value]).apiBaseURL == nil)
    }

    /// Google sign-in is offered only by a build given `GOOGLE_IOS_CLIENT_ID`.
    @Test func readsWhatSignInNeeds() {
        let configured = AppConfiguration(info: ["GIDClientID": "1-a.apps.googleusercontent.com", "WebDomain": "web.test"])
        let unset = AppConfiguration(info: ["GIDClientID": "", "WebDomain": ""])

        #expect(configured.googleClientID == "1-a.apps.googleusercontent.com")
        #expect(configured.webDomain == "web.test")
        #expect(unset.googleClientID == nil)
        #expect(unset.webDomain == nil)
    }
}
