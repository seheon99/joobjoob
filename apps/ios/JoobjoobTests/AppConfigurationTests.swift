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
}
