import Shared
import SwiftUI
import WebKit

struct OtogameLogin: View {
    let session: OtogameSession
    let game: Game
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        VStack(spacing: 0) {
            if let browser = session.browser {
                HStack {
                    if session.checking {
                        ProgressView()
                        Text("正在验证登录状态")
                    } else {
                        Text(session.issue.map { L10n.text($0.rawValue) } ?? L10n.text("登录后点击「完成」验证。"))
                            .foregroundStyle(session.issue == nil ? Color.secondary : .red)
                    }
                    Spacer()
                    Button("重新加载", systemImage: "arrow.clockwise") { browser.reload() }
                        .labelStyle(.iconOnly).disabled(session.checking)
                }.font(.subheadline).padding()
                Divider()
                OtogameBrowser(browser: browser)
            }
        }
        .navigationTitle("Otogame 登录")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.hidden, for: .tabBar)
        .toolbar {
            ToolbarItem(placement: .confirmationAction) {
                Button("完成") {
                    Task {
                        await session.verify(game)
                        if session.connected { dismiss() }
                    }
                }.disabled(session.checking)
            }
        }
        .onDisappear { if !session.connected { session.disconnect() } }
    }
}

private struct OtogameBrowser: UIViewRepresentable {
    let browser: WKWebView
    func makeUIView(context: Context) -> WKWebView { browser }
    func updateUIView(_ webView: WKWebView, context: Context) {}
}
