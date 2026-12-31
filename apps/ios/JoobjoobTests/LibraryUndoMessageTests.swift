import Testing
@testable import Joobjoob

@MainActor
struct LibraryUndoMessageTests {
    @Test func anOlderExpiryCannotDismissANewerUndoMessage() async throws {
        let message = LibraryUndoMessage()
        message.show(for: .seconds(1))
        try await Task.sleep(for: .milliseconds(200))

        message.show(for: .seconds(3))
        try await Task.sleep(for: .milliseconds(1_100))
        #expect(message.isVisible)

        try await Task.sleep(for: .seconds(2))
        #expect(!message.isVisible)
    }
}
