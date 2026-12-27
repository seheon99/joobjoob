import Foundation

/// What a screen over one dataset shows.
enum DatasetStatus: Equatable {
    case loading
    /// Nothing is stored to show.
    case failed(SyncFailure)
    /// The snapshot, with what is stopping the app from updating it.
    case ready(SyncFailure?)
}

extension SyncCoordinator {
    func status(of dataset: SyncDataset, hasSnapshot: Bool) -> DatasetStatus {
        let failure = failure(of: dataset) ?? outage
        if hasSnapshot { return .ready(failure) }
        return failure.map(DatasetStatus.failed) ?? .loading
    }
}

extension SyncFailure {
    var offersRetry: Bool { self == .updateFailed }
}

/// One local day of a Library tab.
struct LibraryDay<Item>: Identifiable {
    let id: Date
    let label: String
    var items: [Item]
}

/// One group per local day, the latest Decision first: 오늘, 어제, then the date and weekday, with the year only when
/// it isn't this one.
func libraryDays<Item>(
    _ items: [Item], decidedAt: (Item) -> Date, now: Date = .now, calendar: Calendar = .current
) -> [LibraryDay<Item>] {
    let today = calendar.startOfDay(for: now)
    let yesterday = calendar.date(byAdding: .day, value: -1, to: today)
    let format = Date.FormatStyle(locale: Locale(identifier: "ko_KR"), calendar: calendar, timeZone: calendar.timeZone)
        .month(.wide).day().weekday(.wide)
    var days: [LibraryDay<Item>] = []
    for item in items.sorted(by: { decidedAt($0) > decidedAt($1) }) {
        let date = decidedAt(item)
        let day = calendar.startOfDay(for: date)
        if days.last?.id == day {
            days[days.count - 1].items.append(item)
            continue
        }
        let label: String
        if day == today {
            label = String(localized: "오늘")
        } else if day == yesterday {
            label = String(localized: "어제")
        } else {
            let isThisYear = calendar.isDate(date, equalTo: now, toGranularity: .year)
            label = date.formatted(isThisYear ? format : format.year())
        }
        days.append(LibraryDay(id: day, label: label, items: [item]))
    }
    return days
}

/// How far a card has to be dragged for letting go to decide.
let swipeTrigger: CGFloat = 80

func swipeDecision(_ translation: CGSize) -> Decision? {
    guard abs(translation.width) > abs(translation.height), abs(translation.width) >= swipeTrigger else { return nil }
    return translation.width > 0 ? .pick : .discard
}

/// Why the Deck has no card (#131).
enum EmptyDeck: Equatable {
    case caughtUp, noSubscription, unknown

    init(rssSubscriptions: Int, hasSubscriptionSnapshot: Bool) {
        self = rssSubscriptions > 0 ? .caughtUp : hasSubscriptionSnapshot ? .noSubscription : .unknown
    }
}

/// Whether a Catalog source is what the user searches for, by its name or what it is about.
func sourceMatches(_ query: String, name: String, summary: String?) -> Bool {
    let needle = query.trimmingCharacters(in: .whitespaces)
    return needle.isEmpty || name.localizedCaseInsensitiveContains(needle)
        || summary?.localizedCaseInsensitiveContains(needle) == true
}

extension [CatalogFeed] {
    /// The stored image of the feed at `url`; nil when it has none, or isn't in the Catalog.
    func imageURL(ofFeed url: String) -> String? {
        first { $0.url == url }?.imageURL
    }
}

extension [CatalogNewsletter] {
    /// The stored image of the newsletter `id`; nil when it has none, or isn't in the Catalog.
    func imageURL(ofNewsletter id: String?) -> String? {
        first { $0.id == id }?.imageURL
    }
}

/// An address the app will open: only the web's.
func webURL(_ text: String) -> URL? {
    guard let url = URL(string: text), ["http", "https"].contains(url.scheme?.lowercased()) else { return nil }
    return url
}

/// Mail HTML as a document that can run no script and load no frame; its styles and images still show.
func letterDocument(_ html: String) -> String {
    """
    <!doctype html><meta charset="utf-8">\
    <meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src https: data:; \
    style-src 'unsafe-inline' https:; font-src https: data:; base-uri 'none'; form-action 'none'">\
    <meta name="referrer" content="no-referrer">\
    <meta name="viewport" content="width=device-width, initial-scale=1">\
    <style>body{margin:16px;font:-apple-system-body;overflow-wrap:anywhere}img{max-width:100%;height:auto}iframe{display:none}</style>
    """ + html
}

enum LetterNavigation: Equatable {
    case load, block
    case openOutside(URL)
}

/// Only the given document loads in place; what the user taps opens outside it.
func letterNavigation(to url: URL, isLinkTap: Bool) -> LetterNavigation {
    if isLinkTap {
        return ["http", "https", "mailto"].contains(url.scheme?.lowercased()) ? .openOutside(url) : .block
    }
    return url.absoluteString == "about:blank" ? .load : .block
}
