import Foundation
import OpenAPIRuntime
import OpenAPIURLSession

/// The client generated from `apps/api`'s `openapi.yaml`, set up the way the API answers. Generated types stay in
/// the networking layer: views use the app's own models.
enum APIClient {
    static func make(
        baseURL: URL,
        transport: any ClientTransport = URLSessionTransport(),
        middlewares: [any ClientMiddleware] = []
    ) -> Client {
        Client(
            serverURL: baseURL,
            configuration: Configuration(dateTranscoder: APIDateTranscoder()),
            transport: transport,
            middlewares: middlewares
        )
    }
}

/// The API writes a second's fraction only when there is one, and the runtime's transcoders each take only one of
/// the two shapes.
private struct APIDateTranscoder: DateTranscoder {
    func encode(_ date: Date) throws -> String {
        date.formatted(.iso8601)
    }

    func decode(_ text: String) throws -> Date {
        do {
            return try Date(text, strategy: .iso8601)
        } catch {
            return try Date(text, strategy: Date.ISO8601FormatStyle(includingFractionalSeconds: true))
        }
    }
}
