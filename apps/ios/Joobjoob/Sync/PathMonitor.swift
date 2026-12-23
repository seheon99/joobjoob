import Foundation
import Network

/// Whether the device has a network path. `start` reports the current state, then every change.
@MainActor
protocol PathMonitor {
    func start(_ onChange: @escaping @MainActor (Bool) -> Void)
    func stop()
}

@MainActor
final class NetworkPathMonitor: PathMonitor {
    private let monitor = NWPathMonitor()

    func start(_ onChange: @escaping @MainActor (Bool) -> Void) {
        monitor.pathUpdateHandler = { path in
            let isOnline = path.status == .satisfied
            // The main queue keeps the changes in order; a new task each time wouldn't promise to.
            MainActor.assumeIsolated { onChange(isOnline) }
        }
        monitor.start(queue: .main)
    }

    func stop() {
        monitor.cancel()
    }
}
