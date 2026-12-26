import Foundation

@MainActor
protocol SyncClock {
    var now: Date { get }
    func sleep(seconds: TimeInterval) async throws
}

struct SystemClock: SyncClock {
    var now: Date { .now }

    func sleep(seconds: TimeInterval) async throws {
        try await Task.sleep(for: .seconds(seconds))
    }
}
