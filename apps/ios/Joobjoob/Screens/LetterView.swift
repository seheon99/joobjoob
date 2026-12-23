import SwiftUI
import WebKit

/// A letter or a mail: its HTML where it has one, else its text. No script runs, and nothing but what the reader
/// taps leads anywhere.
struct LetterContent: View {
    let html: String?
    let text: String?

    var body: some View {
        if let html {
            LetterView(html: html)
                // Mail is written for a white page.
                .background(Color.white)
        } else {
            ScrollView {
                Text(verbatim: text ?? String(localized: "(본문 없음)"))
                    .textStyle(.uiBody)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(Spacing.gutter)
                    .textSelection(.enabled)
            }
        }
    }
}

private struct LetterView: UIViewRepresentable {
    let html: String

    @Environment(\.openURL) private var openURL

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIView(context: Context) -> WKWebView {
        let configuration = WKWebViewConfiguration()
        configuration.defaultWebpagePreferences.allowsContentJavaScript = false
        configuration.websiteDataStore = .nonPersistent()
        configuration.dataDetectorTypes = []
        let view = WKWebView(frame: .zero, configuration: configuration)
        // A preview would load the page a finger rests on.
        view.allowsLinkPreview = false
        view.navigationDelegate = context.coordinator
        return view
    }

    func updateUIView(_ view: WKWebView, context: Context) {
        context.coordinator.open = { openURL($0) }
        guard context.coordinator.html != html else { return }
        context.coordinator.html = html
        view.loadHTMLString(letterDocument(html), baseURL: nil)
    }

    @MainActor
    final class Coordinator: NSObject, WKNavigationDelegate {
        var html: String?
        var open: (URL) -> Void = { _ in }

        func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction) async
            -> WKNavigationActionPolicy
        {
            guard let url = action.request.url else { return .cancel }
            switch letterNavigation(to: url, isLinkTap: action.navigationType == .linkActivated) {
            case .load:
                return .allow
            case .block:
                return .cancel
            case .openOutside(let url):
                open(url)
                return .cancel
            }
        }
    }
}
