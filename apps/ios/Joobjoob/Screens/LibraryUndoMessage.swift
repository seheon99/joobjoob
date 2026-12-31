import Observation

@MainActor
@Observable
final class LibraryUndoMessage {
    private(set) var isVisible = false

    @ObservationIgnored private var dismissalTask: Task<Void, Never>?

    func show(for duration: Duration = .seconds(4)) {
        dismissalTask?.cancel()
        isVisible = true
        dismissalTask = Task { [weak self] in
            do {
                try await Task.sleep(for: duration)
            } catch {
                return
            }
            guard let self else { return }
            isVisible = false
            dismissalTask = nil
        }
    }

    func dismiss() {
        dismissalTask?.cancel()
        dismissalTask = nil
        isVisible = false
    }
}
