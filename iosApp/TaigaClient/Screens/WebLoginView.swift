import Shared
import SwiftUI
import WebKit

/// In-app browser for SSO sign-in. Every navigation, including server redirects, goes through
/// `LoginStore.onWebNavigation`; the redirect back to Taiga with the one-time code is cancelled
/// and exchanged natively. While the Taiga front-end itself shows, its session storage is polled
/// so sign-in methods the app doesn't know also complete.
///
/// `ASWebAuthenticationSession` can't be used: providers redirect to the *server's* https
/// address, which only an embedded web view can intercept.
struct WebLoginView: View {
    let request: WebLoginRequest
    let store: LoginStore
    @State private var host = ""
    @State private var isSecure = true
    @State private var isLoading = true

    var body: some View {
        NavigationStack {
            LoginWebView(url: URL(string: request.url)!, store: store, host: $host, isSecure: $isSecure, isLoading: $isLoading)
                .ignoresSafeArea(edges: .bottom)
                .overlay(alignment: .top) { if isLoading { ProgressView().padding(8) } }
                .navigationTitle(request.title)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("Cancel") { store.cancelWebLogin() }
                    }
                    ToolbarItem(placement: .principal) {
                        VStack(spacing: 0) {
                            Text(request.title).font(.headline).lineLimit(1)
                            Label(host, systemImage: isSecure ? "lock.fill" : "lock.open")
                                .font(.caption2)
                                .foregroundStyle(isSecure ? Color.secondary : Color.red)
                        }
                    }
                }
        }
        .interactiveDismissDisabled()
    }
}

private struct LoginWebView: UIViewRepresentable {
    let url: URL
    let store: LoginStore
    @Binding var host: String
    @Binding var isSecure: Bool
    @Binding var isLoading: Bool

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    func makeUIView(context: Context) -> WKWebView {
        let configuration = WKWebViewConfiguration()
        // A fresh, throwaway session per sign-in: no cookies from other accounts leak in.
        configuration.websiteDataStore = .nonPersistent()
        let webView = WKWebView(frame: .zero, configuration: configuration)
        webView.navigationDelegate = context.coordinator
        webView.allowsBackForwardNavigationGestures = true
        context.coordinator.startPolling(webView)
        webView.load(URLRequest(url: url))
        return webView
    }

    func updateUIView(_ webView: WKWebView, context: Context) {}

    static func dismantleUIView(_ webView: WKWebView, coordinator: Coordinator) {
        coordinator.timer?.invalidate()
        webView.stopLoading()
    }

    final class Coordinator: NSObject, WKNavigationDelegate {
        let parent: LoginWebView
        var timer: Timer?

        init(_ parent: LoginWebView) { self.parent = parent }

        /// Single-page front-ends log in without a page load; poll their session while they show.
        func startPolling(_ webView: WKWebView) {
            timer = Timer.scheduledTimer(withTimeInterval: 1.5, repeats: true) { [weak self, weak webView] _ in
                guard let self, let webView else { return }
                MainActor.assumeIsolated { self.readStorage(webView) }
            }
        }

        func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction, decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
            guard action.targetFrame?.isMainFrame != false, let url = action.request.url else {
                decisionHandler(.allow)
                return
            }
            decisionHandler(parent.store.onWebNavigation(url: url.absoluteString) ? .cancel : .allow)
        }

        func webView(_ webView: WKWebView, didReceiveServerRedirectForProvisionalNavigation navigation: WKNavigation!) {
            // Redirects normally pass through decidePolicyFor too; this is a safety net.
            if let url = webView.url, parent.store.onWebNavigation(url: url.absoluteString) {
                webView.stopLoading()
            }
        }

        func webView(_ webView: WKWebView, didCommit navigation: WKNavigation!) {
            parent.host = webView.url?.host() ?? ""
            parent.isSecure = webView.url?.scheme == "https"
            parent.isLoading = true
        }

        func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
            parent.isLoading = false
            readStorage(webView)
        }

        func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) {
            parent.isLoading = false
        }

        func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
            parent.isLoading = false
        }

        private func readStorage(_ webView: WKWebView) {
            guard let url = webView.url?.absoluteString, parent.store.shouldReadWebStorage(url: url) else { return }
            webView.evaluateJavaScript(WebLoginFlow.companion.STORAGE_SCRIPT) { [weak self] result, _ in
                self?.parent.store.onWebStorage(result: result as? String)
            }
        }
    }
}
