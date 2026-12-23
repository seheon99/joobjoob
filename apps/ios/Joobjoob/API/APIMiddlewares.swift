import Foundation
import HTTPTypes
import OpenAPIRuntime

struct BearerMiddleware: ClientMiddleware {
    let token: String

    func intercept(
        _ request: HTTPRequest, body: HTTPBody?, baseURL: URL, operationID: String,
        next: @Sendable (HTTPRequest, HTTPBody?, URL) async throws -> (HTTPResponse, HTTPBody?)
    ) async throws -> (HTTPResponse, HTTPBody?) {
        var request = request
        request.headerFields[.authorization] = "Bearer \(token)"
        return try await next(request, body, baseURL)
    }
}

/// The runtime wraps what a transport or a middleware throws, sometimes more than once.
func cause(of error: any Error) -> any Error {
    var error = error
    while let wrapped = error as? ClientError {
        error = wrapped.underlyingError
    }
    return error
}

/// What a request showed about the server.
enum ServerAnswer {
    case answered
    case unreachable
    case signedOut
}

/// Tells every request's outcome, writes included, whether or not its caller looks.
struct ObservingMiddleware: ClientMiddleware {
    let observe: @Sendable (ServerAnswer) async -> Void

    func intercept(
        _ request: HTTPRequest, body: HTTPBody?, baseURL: URL, operationID: String,
        next: @Sendable (HTTPRequest, HTTPBody?, URL) async throws -> (HTTPResponse, HTTPBody?)
    ) async throws -> (HTTPResponse, HTTPBody?) {
        do {
            let (response, responseBody) = try await next(request, body, baseURL)
            await observe(answer(response, operationID: operationID))
            return (response, responseBody)
        } catch {
            if let transport = cause(of: error) as? URLError, transport.code != .cancelled {
                await observe(.unreachable)
            }
            throw error
        }
    }

    private func answer(_ response: HTTPResponse, operationID: String) -> ServerAnswer {
        switch response.status.code {
        // A sign-in's 401 can mean a bad ID token or nonce, with the session still good.
        case 401 where operationID != "sessionSignIn":
            .signedOut
        case 502, 503, 504:
            isFeedError(response, operationID: operationID) ? .answered : .unreachable
        default:
            .answered
        }
    }

    /// The API answers 502 itself when the RSS feed, not the API, can't be read.
    private func isFeedError(_ response: HTTPResponse, operationID: String) -> Bool {
        ["rssSubscriptionPreview", "rssSubscriptionSubscribe"].contains(operationID)
            && response.headerFields[.contentType]?.hasPrefix("application/problem+json") == true
    }
}

/// An answer that isn't a success, thrown before the generated client reads it so that every read fails alike.
struct HTTPFailure: Error {
    let status: Int
    let retryAfter: String?
}

struct FailingStatusMiddleware: ClientMiddleware {
    func intercept(
        _ request: HTTPRequest, body: HTTPBody?, baseURL: URL, operationID: String,
        next: @Sendable (HTTPRequest, HTTPBody?, URL) async throws -> (HTTPResponse, HTTPBody?)
    ) async throws -> (HTTPResponse, HTTPBody?) {
        let (response, responseBody) = try await next(request, body, baseURL)
        guard response.status.kind == .successful else {
            throw HTTPFailure(status: response.status.code, retryAfter: response.headerFields[.retryAfter])
        }
        return (response, responseBody)
    }
}
