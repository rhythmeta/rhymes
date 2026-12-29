import Shared
import SwiftUI
import WebKit

enum OtogameIssue: String, Error {
    case login = "请先登录 Otogame。"
    case expired = "Otogame 登录状态已过期，请重新登录。"
    case invalid = "无法读取游玩记录，请检查游戏绑定和网络连接。"
}

@Observable final class OtogameSession {
    private(set) var connected = false
    private(set) var checking = false
    private(set) var issue: OtogameIssue?
    private(set) var browser: WKWebView?

    func open(_ game: Game) {
        let configuration = WKWebViewConfiguration()
        configuration.websiteDataStore = .nonPersistent()
        configuration.userContentController.addUserScript(WKUserScript(
            source: Self.gameSession, injectionTime: .atDocumentStart, forMainFrameOnly: true
        ))
        let web = WKWebView(frame: .zero, configuration: configuration)
        web.allowsBackForwardNavigationGestures = true
        web.scrollView.contentInsetAdjustmentBehavior = .never
        let slug = game == .maimai ? "maimai" : "chunithm"
        guard let url = URL(string: "https://u.otogame.net/\(slug)/music") else { return }
        issue = nil
        browser = web
        web.load(URLRequest(url: url))
    }

    func disconnect() {
        browser?.stopLoading()
        browser = nil
        connected = false
        checking = false
        issue = nil
    }

    func verify(_ game: Game) async {
        guard let web = browser, !checking else { return }
        checking = true
        issue = nil
        defer { if web === browser { checking = false } }
        do {
            _ = try await read(game, page: 1)
            if web === browser { connected = true }
        } catch {
            if web === browser { issue = error as? OtogameIssue ?? .invalid }
        }
    }

    func fetch(_ profile: Profile, catalog: InstalledCatalog, version: String,
               progress: (Int, Int) -> Void) async throws -> OtogameBatch {
        guard connected, profile.server == .jp else { throw OtogameIssue.login }
        var pages: [String] = []
        do {
            for page in 1...4 {
                try Task.checkCancellation()
                let result = try await read(profile.game, page: page)
                pages.append(result.json)
                progress(page, result.total)
                if result.empty || page >= result.total { break }
            }
        } catch OtogameIssue.expired {
            disconnect()
            throw OtogameIssue.expired
        }
        try Task.checkCancellation()
        let rating = profile.game == .maimai ? try? await read(profile.game, page: nil).json : nil
        try Task.checkCancellation()
        return try await IosScoreBatches.shared.otogame(pages: pages, rating: rating, profile: profile,
                                                       catalog: catalog, version: version)
    }

    // Keep the website session inside WebKit. Only game results cross the native bridge.
    private func read(_ game: Game, page: Int?) async throws -> (json: String, total: Int, empty: Bool) {
        guard let browser, browser.url?.host == "u.otogame.net" else { throw OtogameIssue.login }
        let slug = game == .maimai ? "maimai" : "chunithm"
        let path = page.map { "playlog?page=\($0)" } ?? "rating"
        let value = try await browser.callAsyncJavaScript(Self.request,
            arguments: ["path": "/api/game/\(slug)/\(path)", "page": page ?? 0], in: nil, contentWorld: .page)
        guard let result = value as? [String: Any] else { throw OtogameIssue.invalid }
        if result["expired"] as? Bool == true { throw connected ? OtogameIssue.expired : OtogameIssue.login }
        guard let json = result["json"] as? String, let total = result["total"] as? Int else { throw OtogameIssue.invalid }
        return (json, min(4, max(1, total)), result["empty"] as? Bool == true)
    }

    // Reuse only same-origin game authorization inside the temporary page.
    // Keep it in a closure, never in Swift, persistent storage or a public property.
    private static let gameSession = #"""
    (() => {
        if (location.origin !== 'https://u.otogame.net') return;
        const send = window.fetch.bind(window);
        let authorization;
        function remember(url, header) {
            if (!header || !/^Bearer \S+$/i.test(header) || header.length > 16384) return;
            const target = new URL(url, document.baseURI);
            if (target.origin === location.origin && /^\/api\/game\/(maimai|chunithm)\//.test(target.pathname)) {
                authorization = header;
            }
        }

        window.fetch = function(input, init) {
            try {
                const request = input instanceof Request ? input : null;
                const headers = new Headers(init?.headers ?? request?.headers);
                remember(request?.url ?? input, headers.get('Authorization'));
            } catch {}
            return send(input, init);
        };
        const urls = new WeakMap();
        const xhr = XMLHttpRequest.prototype;
        const open = xhr.open, setHeader = xhr.setRequestHeader;
        xhr.open = function(method, url) {
            const result = open.apply(this, arguments);
            urls.set(this, url);
            return result;
        };
        xhr.setRequestHeader = function(name, value) {
            const result = setHeader.apply(this, arguments);
            if (/^authorization$/i.test(name)) {
                try { remember(urls.get(this), value); } catch {}
            }
            return result;
        };

        window.rhymesGameRequest = path => {
            if (!/^\/api\/game\/(maimai|chunithm)\/(playlog\?page=[1-4]|rating)$/.test(path)) return;
            const headers = {Accept:'application/json'};
            if (authorization) {
                headers.Authorization = authorization;
            } else {
                const token = localStorage.getItem('TOKEN') || sessionStorage.getItem('TOKEN');
                if (token) headers.Authorization = /^Bearer /i.test(token) ? token : 'Bearer ' + token;
            }
            return send(location.origin + path, {headers, mode:'same-origin', redirect:'error',
                cache:'no-store', signal:AbortSignal.timeout(30000)});
        };
    })();
    """#

    private static let request = #"""
    if (location.origin !== 'https://u.otogame.net') return {expired:true};
    const response = await window.rhymesGameRequest(path);
    if ([401,403].includes(response.status)) return {expired:true};
    if (!response.ok) return null;
    const {code, data} = await response.json();
    if (['unauthorized','forbidden'].includes(code)) return {expired:true};
    if (code !== 'ok' && !(page === 0 && code == null)) return null;
    if (page && (!Array.isArray(data.data) || Number(data.pagination?.page) !== page)) return null;
    return {json:JSON.stringify(data), total:page ? Number(data.pagination.total_page) : 1,
            empty:page && data.data.length === 0};
    """#
}
