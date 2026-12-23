import Foundation
import HTTPTypes
import OpenAPIRuntime
import Testing

@testable import Joobjoob

struct APIClientTests {
    @Test func subscriptionsDecodeAsTheKindTheyName() async throws {
        let client = APIClient.make(baseURL: baseURL, transport: StubTransport(json: """
            {"subscriptions":[
              {"kind":"NEWSLETTER","newsletterId":"geek-news","name":"GeekNews","state":"ACTIVE",
               "lastError":null,"latestLetterAt":"2026-12-01T09:00:00Z","unsubscribeUrl":null,
               "actions":["UNSUBSCRIBE"],"signup":null},
              {"kind":"REQUEST","id":"0193a5b0-0000-7000-8000-000000000001","nameOrUrl":"Some letter",
               "status":"REQUESTED","newsletterId":null,"name":null,"reason":null}
            ]}
            """))

        let items = try await client.newsletterSubscriptions().ok.body.json.subscriptions

        try #require(items.count == 2)
        guard case .newsletter(let newsletter) = items[0], case .request(let request) = items[1] else {
            Issue.record("decoded as \(items)")
            return
        }
        #expect(newsletter.value2.newsletterId == "geek-news")
        #expect(newsletter.value2.actions == [.unsubscribe])
        #expect(request.value2.nameOrUrl == "Some letter")
    }

    /// Java writes a fraction only when the instant has one, with 3, 6 or 9 digits. Expected values are
    /// seconds since 1970 for 2026-12-01T09:00:00Z, worked out apart from the client.
    @Test(arguments: [
        ("2026-12-01T09:00:00Z", 1_796_115_600.0),
        ("2026-12-01T09:00:00.500Z", 1_796_115_600.5),
        ("2026-12-01T09:00:00.250000Z", 1_796_115_600.25),
        ("2026-12-01T09:00:00.125000000Z", 1_796_115_600.125),
    ])
    func datesDecodeWithOrWithoutAFraction(text: String, seconds: TimeInterval) async throws {
        let client = APIClient.make(baseURL: baseURL, transport: StubTransport(json: """
            {"articleId":"0193a5b0-0000-7000-8000-000000000001","state":"PICKED","changedAt":"\(text)"}
            """))

        let stored = try await client.articleStateWrite(
            path: .init(id: "0193a5b0-0000-7000-8000-000000000001"),
            body: .json(.init(state: .picked))
        ).ok.body.json

        #expect(abs(stored.changedAt.timeIntervalSince1970 - seconds) < 0.001)
    }
}

let baseURL = URL(string: "https://api.test")!

/// Answers every request with one JSON body.
struct StubTransport: ClientTransport {
    let json: String

    func send(_ request: HTTPRequest, body: HTTPBody?, baseURL: URL, operationID: String) async throws
        -> (HTTPResponse, HTTPBody?)
    {
        (HTTPResponse(status: .ok, headerFields: [.contentType: "application/json"]), HTTPBody(json))
    }
}
