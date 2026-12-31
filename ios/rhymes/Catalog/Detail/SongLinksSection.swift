import SwiftUI
import Shared

struct SongLinksSection: View {
    let song: DetailSong
    var body: some View {
        let regions = song.context.regions
        VStack(spacing: 20) {
            if song.context.profile.game != .ongeki {
                HStack(spacing: 12) {
                    ForEach(["jp", "intl", "cn"], id: \.self) { region in
                        let available = regions.contains(region)
                        VStack(spacing: 3) {
                            Text(region == "jp" ? "🇯🇵" : region == "cn" ? "🇨🇳" : "🌏").font(.system(size: 22))
                                .opacity(available ? 1 : 0.55)
                            Text(region == "jp" ? L10n.text("日本") : region == "cn" ? L10n.text("中国") : L10n.text("国际")).font(.system(size: 9, weight: .medium))
                                .foregroundStyle(available ? AnyShapeStyle(.primary) : AnyShapeStyle(.secondary))
                        }
                        .saturation(available ? 1 : 0)
                        .accessibilityLabel("\(L10n.text(region == "jp" ? "日本" : region == "cn" ? "中国" : "国际")), \(L10n.text(available ? "可游玩" : "未收录"))")
                    }
                    Spacer()
                    if song.context.profile.game == .maimai {
                        Label(song.isLocked ? L10n.text("需要解锁") : L10n.text("无需解锁"), systemImage: song.isLocked ? "lock.fill" : "lock.open.fill")
                            .font(.caption.bold())
                            .foregroundStyle(song.isLocked ? Color.orange : .green)
                    }
                }.padding(.horizontal, 16).padding(.vertical, 14)
                    .background(.ultraThinMaterial, in: .rect(cornerRadius: 14))
                    .overlay { RoundedRectangle(cornerRadius: 14).strokeBorder(.primary.opacity(0.06)) }
            }
            HStack(spacing: 12) {
                Image(systemName: "magnifyingglass").foregroundStyle(.secondary).font(.system(size: 12))
                if let youtube = searchURL(base: "https://www.youtube.com/results", parameter: "search_query") {
                    Link(destination: youtube) { Label("YouTube", systemImage: "play.rectangle.fill").foregroundStyle(.red).padding(.horizontal, 10).padding(.vertical, 5).background(.red.opacity(0.08), in: .capsule) }
                }
                if let bilibili = searchURL(base: "https://search.bilibili.com/all", parameter: "keyword") {
                    Link(destination: bilibili) { Label("Bilibili", systemImage: "video.fill").foregroundStyle(.cyan).padding(.horizontal, 10).padding(.vertical, 5).background(.cyan.opacity(0.08), in: .capsule) }
                }
                Spacer(minLength: 0)
            }.font(.system(size: 11, weight: .semibold)).padding(.horizontal, 16).padding(.vertical, 12)
                .background(.ultraThinMaterial, in: .rect(cornerRadius: 16))
                .overlay { RoundedRectangle(cornerRadius: 16).strokeBorder(.primary.opacity(0.06)) }
        }
    }
    private func searchURL(base: String, parameter: String) -> URL? {
        var url = URLComponents(string: base)
        let game = song.context.profile.game == .maimai ? "maimai" : song.context.profile.game.label
        url?.queryItems = [URLQueryItem(name: parameter, value: game + " " + song.title)]
        return url?.url
    }
}
