import Foundation
import Observation
import OpenAPIRuntime
import OpenAPIURLSession
import SwiftData

/// Everything fetched once per process. All but the Feed are stored; its owner registers how to load it.
enum SyncDataset: String, CaseIterable {
    case library, subscriptions, catalogs, account, feed
}

enum SyncFailure: Equatable {
    case offline
    case serverUnreachable
    case updateFailed
}

/// Syncs each dataset successfully once per process, and says why when it can't. A new one is made for each signed-in
/// user; stop it before deleting their store.
@MainActor
@Observable
final class SyncCoordinator {
    private static let attempts = 3
    private static let longestWait: TimeInterval = 60

    /// The server answered 401. Nothing more is synced.
    private(set) var isSignedOut = false
    /// Set by a 429 asking for more than a minute: until then no trigger syncs, the manual one included. It stays set,
    /// in the past, until a trigger after it.
    private(set) var blockedUntil: Date?
    /// Counts the changes to the store, for what reads it outside a `@Query`.
    private(set) var revision = 0
    private var isOnline = true
    private var isServerUnreachable = false
    private var synced: Set<SyncDataset> = []
    private var failures: [SyncDataset: SyncFailure] = [:]
    private var flights: [SyncDataset: Task<Void, Never>] = [:]

    /// For every request with this session's token. Anything but success is thrown, so the failure can be told apart.
    var client: Client { madeClient }

    // Set in `init`, after what it reports to.
    @ObservationIgnored private var madeClient: Client!
    @ObservationIgnored let store: ModelContainer
    @ObservationIgnored private let pathMonitor: any PathMonitor
    @ObservationIgnored private let clock: any SyncClock
    @ObservationIgnored private let jitter: () -> Double
    @ObservationIgnored private var loads: [SyncDataset: () async throws -> ApplySnapshot] = [:]
    /// Local writes made while their dataset was being fetched, to make again over what arrives.
    @ObservationIgnored private var edits: [SyncDataset: [ApplySnapshot]] = [:]
    @ObservationIgnored private var recoveries = 0
    /// The end of the last `Retry-After`, which even an accepted trigger waits out.
    @ObservationIgnored private var notBefore = Date.distantPast
    @ObservationIgnored private var isStarted = false
    @ObservationIgnored private var isStopped = false
    @ObservationIgnored private var refreshes: [SyncDataset: Task<Void, Never>] = [:]

    init(
        baseURL: URL, token: String, store: ModelContainer, transport: any ClientTransport = URLSessionTransport(),
        pathMonitor: any PathMonitor = NetworkPathMonitor(), clock: any SyncClock = SystemClock(),
        jitter: @escaping () -> Double = { .random(in: 0.5...1.5) }
    ) {
        self.store = store
        self.pathMonitor = pathMonitor
        self.clock = clock
        self.jitter = jitter
        let observing = ObservingMiddleware { [weak self] answer in await self?.observed(answer) }
        madeClient = APIClient.make(
            baseURL: baseURL, transport: transport,
            middlewares: [BearerMiddleware(token: token), FailingStatusMiddleware(), observing])
        let loader = SnapshotLoader(baseURL: baseURL, client: client, store: store)
        loads = [
            .library: loader.library, .subscriptions: loader.subscriptions, .catalogs: loader.catalogs,
            .account: loader.account,
        ]
    }

    /// Why nothing can be written to the server now; swiping and subscription changes are disabled while it's set.
    var outage: SyncFailure? {
        if !isOnline { .offline } else if isServerUnreachable { .serverUnreachable } else { nil }
    }

    /// Why a dataset isn't synced yet; nil once it is, or before its first attempt has ended. Only `.updateFailed`
    /// offers a manual retry, disabled while `blockedUntil` is set.
    func failure(of dataset: SyncDataset) -> SyncFailure? {
        if synced.contains(dataset) { return nil }
        if !isOnline { return .offline }
        // A block also holds back a dataset that never got to fail itself.
        return failures[dataset] ?? (blockedUntil == nil ? nil : .updateFailed)
    }

    func isSyncing(_ dataset: SyncDataset) -> Bool {
        flights[dataset] != nil
    }

    func hasSynced(_ dataset: SyncDataset) -> Bool {
        synced.contains(dataset)
    }

    /// Call once, at launch. Syncs, and syncs again whenever the network comes back.
    func start() {
        guard !isStarted, !isStopped else { return }
        isStarted = true
        pathMonitor.start { [weak self] isOnline in self?.pathChanged(isOnline) }
    }

    /// Call when the app comes to the foreground.
    func foreground() {
        // With nothing left to sync, only a write can show the server is still away: let the user try one.
        if flights.isEmpty { isServerUnreachable = false }
        sync()
    }

    /// The manual retry button.
    func retry(_ dataset: SyncDataset) {
        sync(dataset)
    }

    /// Reloads a snapshot from the server after its screen is opened again.
    func refresh(_ dataset: SyncDataset) async {
        guard !isStopped, let load = loads[dataset] else { return }
        if let flight = flights[dataset] { await flight.value }
        if let refresh = refreshes[dataset] {
            await refresh.value
            return
        }
        let refresh = Task { @MainActor in
            edits[dataset] = nil
            defer {
                edits[dataset] = nil
                refreshes[dataset] = nil
            }
            do {
                let apply = try await load()
                try save { context in
                    try apply(context)
                    for edit in edits[dataset] ?? [] { try edit(context) }
                }
                synced.insert(dataset)
                failures[dataset] = nil
            } catch {
                failures[dataset] = classify(cause(of: error))
            }
        }
        refreshes[dataset] = refresh
        await refresh.value
    }

    /// Adds a dataset this doesn't store itself. `load` uses `client`; what it returns runs once it has succeeded.
    func register(_ dataset: SyncDataset, load: @escaping () async throws -> ApplySnapshot) {
        loads[dataset] = load
        if isStarted { sync(dataset) }
    }

    /// Writes to the store what the server has just accepted, so that nothing is refetched. `edit` may run a second
    /// time, over a sync that was under way, so it makes its models itself. Does nothing once stopped.
    func update(_ dataset: SyncDataset, _ edit: @escaping ApplySnapshot) throws {
        guard !isStopped else { return }
        if flights[dataset] != nil || refreshes[dataset] != nil {
            edits[dataset, default: []].append(edit)
        }
        try save(edit)
    }

    /// Ends all syncing, for good: nothing is written after this.
    func stop() {
        isStopped = true
        pathMonitor.stop()
        flights.values.forEach { $0.cancel() }
    }

    /// Returns once no sync is running.
    func settled() async {
        while let flight = flights.values.first {
            await flight.value
        }
    }

    private func pathChanged(_ isOnline: Bool) {
        if isOnline, !self.isOnline {
            recoveries += 1
            isServerUnreachable = false
        }
        self.isOnline = isOnline
        sync()
    }

    private func observed(_ answer: ServerAnswer) {
        switch answer {
        case .answered: isServerUnreachable = false
        case .unreachable: isServerUnreachable = true
        case .signedOut: isSignedOut = true
        }
    }

    private func sync() {
        SyncDataset.allCases.forEach(sync)
    }

    /// Starts a cycle, unless one is running: a second trigger joins it.
    private func sync(_ dataset: SyncDataset) {
        if let blockedUntil {
            guard clock.now >= blockedUntil else { return }
            self.blockedUntil = nil
        }
        guard !isStopped, !isSignedOut, isOnline, !synced.contains(dataset), flights[dataset] == nil,
            let load = loads[dataset]
        else { return }
        flights[dataset] = Task {
            defer {
                flights[dataset] = nil
                edits[dataset] = nil
            }
            var seen: Int
            repeat {
                seen = recoveries
                await cycle(dataset, load)
            } while seen != recoveries && !synced.contains(dataset) && canAttempt
        }
    }

    private var canAttempt: Bool {
        !Task.isCancelled && !isSignedOut && isOnline && blockedUntil == nil
    }

    private func cycle(_ dataset: SyncDataset, _ load: () async throws -> ApplySnapshot) async {
        var backoff: TimeInterval = 0
        for attempt in 1...Self.attempts {
            guard canAttempt else { return }
            let wait = max(backoff, notBefore.timeIntervalSince(clock.now))
            if wait > 0 {
                guard (try? await clock.sleep(seconds: wait)) != nil else { return }
            }
            guard canAttempt else { return }
            do {
                edits[dataset] = nil
                let apply = try await load()
                guard !Task.isCancelled else { return }
                try save { context in
                    try apply(context)
                    context.insert(SyncRecord(dataset: dataset.rawValue))
                }
                for edit in edits[dataset] ?? [] {
                    try save(edit)
                }
                synced.insert(dataset)
                failures[dataset] = nil
                return
            } catch {
                guard !Task.isCancelled else { return }
                let failure = cause(of: error)
                failures[dataset] = classify(failure)
                backoff = pow(2, Double(attempt - 1)) * jitter()
                if let limit = failure as? HTTPFailure, limit.status == 429 {
                    let wait = retryAfter(limit) ?? backoff
                    notBefore = max(notBefore, clock.now + wait)
                    backoff = 0
                    if wait > Self.longestWait {
                        blockedUntil = notBefore
                        return
                    }
                    if attempt == Self.attempts { return }
                }
            }
        }
    }

    /// One transaction: a failure leaves the store as it was.
    private func save(_ write: ApplySnapshot) throws {
        let context = store.mainContext
        do {
            try context.transaction { try write(context) }
            revision += 1
        } catch {
            context.rollback()
            throw error
        }
    }

    private func classify(_ error: any Error) -> SyncFailure {
        switch error {
        case is URLError: isOnline ? .serverUnreachable : .offline
        case let answer as HTTPFailure where [502, 503, 504].contains(answer.status): .serverUnreachable
        default: .updateFailed
        }
    }

    /// Either of the header's forms: seconds, or an HTTP date.
    private func retryAfter(_ failure: HTTPFailure) -> TimeInterval? {
        guard let value = failure.retryAfter else { return nil }
        if let seconds = TimeInterval(value) { return seconds }
        let format = DateFormatter()
        format.locale = Locale(identifier: "en_US_POSIX")
        format.dateFormat = "EEE, dd MMM yyyy HH:mm:ss zzz"
        return format.date(from: value).map { $0.timeIntervalSince(clock.now) }
    }
}
