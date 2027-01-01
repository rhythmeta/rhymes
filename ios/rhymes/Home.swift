import SwiftUI
import Shared

struct Home: View {
    @Environment(AppStore.self) private var store
    let player: Profile
    let overPower: OverPowerReport?
    let overPowerFailed: Bool

    private var mai: Bool { player.game == .maimai }

    var body: some View {
        HomeProfileSwitcher(player: player, profiles: store.library?.profiles ?? [],
                            allowsEditing: true, selectProfile: store.select) { card in
            ScrollView {
                VStack(spacing: 16) {
                    card
                    NavigationLink { BestTableView(player: player).id(player.id) } label: { bestBanner }
                    LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 16), count: 2), spacing: 16) {
                        ForEach(player.game == .ongeki ? [HomeTool.scores, .random, .recommendation, .constants, .plate, .community, .collections, .collectibles] : HomeTool.tools(mai: mai), id: \.self) { tool in
                            let feature = tool.card(for: player.game)
                            switch tool {
                            case .random:
                                NavigationLink { RandomSongs(player: player).id(player) } label: { feature }
                            case .recommendation:
                                NavigationLink { RecommendationPage(player: player).id(player.id) } label: { feature }
                            case .constants:
                                NavigationLink { ConstantsPage(player: player).id(player.id) } label: { feature }
                            case .collectibles:
                                NavigationLink { CollectibleBrowser(player: player).id(player.id) } label: { feature }
                            case .plate:
                                NavigationLink { PlatePage(player: player).id(player.id) } label: { feature }
                            case .dan:
                                NavigationLink { DanList(player: player).id(player.id) } label: { feature }
                            case .scores:
                                NavigationLink { HomeScores(player: player).id(player.id) } label: { feature }
                            case .community:
                                NavigationLink { CommunityAliasPage(player: player).id(player.id) } label: { feature }
                            case .collections:
                                NavigationLink { CollectionsPage() } label: { feature }
                            case .overPower:
                                NavigationLink {
                                    OverPowerView(player: player, report: overPower, failed: overPowerFailed).id(player.id)
                                } label: {
                                    if let all = overPower?.all, all.recordedCount > 0 {
                                        FeatureCard(feature.title, L10n.text("全曲 OP 率 ") + all.points.rateText, feature.symbol, feature.colors)
                                    } else {
                                        feature
                                    }
                                }
                            }
                        }
                    }
                    if store.state(player.game).catalog == nil {
                        MissingCatalog(game: player.game).frame(minHeight: 180)
                    }
                }
                .buttonStyle(.plain)
                .padding(16)
            }
        }
        .background(Color(.systemGroupedBackground))
        .navigationTitle("主页")
    }

    private var bestBanner: some View {
        HStack {
            Image(systemName: "trophy.fill").font(.system(size: 20)).foregroundStyle(.orange)
            VStack(alignment: .leading, spacing: 2) {
                Text(player.game == .ongeki ? L10n.text("查看 Best 110 成绩表") : L10n.text("查看 Best 50 成绩表")).font(.system(size: 16, weight: .bold))
                Text(player.game == .ongeki ? L10n.text("基于 B50 + N10 + P50 计算的 Rating") : mai ? L10n.text("基于 B35 + B15 计算的 DX Rating") : L10n.text("基于 B30 + N20 计算的 Rating"))
                    .font(.system(size: 11)).foregroundStyle(.secondary)
            }
            Spacer()
            Image(systemName: "chevron.right").font(.system(size: 14, weight: .bold)).foregroundStyle(.secondary.opacity(0.5))
        }
        .padding(.horizontal, 20).padding(.vertical, 14)
        .background(.orange.opacity(0.1), in: .rect(cornerRadius: 16))
        .overlay { RoundedRectangle(cornerRadius: 16).stroke(.orange.opacity(0.2)) }
    }
}

enum HomeTool {
    case random, recommendation, scores, constants, overPower, plate, dan, community, collections, collectibles

    static func tools(mai: Bool) -> [HomeTool] {
        var tools: [HomeTool] = [.random, .recommendation, .scores, .constants]
        if !mai { tools.append(.overPower) }
        tools += [.plate, .dan, .community, .collections]
        tools.append(.collectibles)
        return tools
    }

    func card(for game: Game) -> FeatureCard {
        if self == .recommendation && game == .ongeki {
            return FeatureCard(L10n.text("吃分推荐"), L10n.text("查看推分目标与预计增益"), "sparkles", [.orange, .red])
        }
        if self == .collectibles && game == .ongeki {
            return FeatureCard(L10n.text("收藏品查询"), L10n.text("按名称或 ID 查找卡片、称号、姓名框等"), "rectangle.stack.badge.person.crop.fill", [.cyan, .indigo])
        }
        if self == .collectibles && game != .maimai {
            return FeatureCard(L10n.text("收藏品查询"), L10n.text("按名称或 ID 查找称号、角色、姓名框等"), "rectangle.stack.badge.person.crop.fill", [.cyan, .indigo])
        }
        return card
    }

    var card: FeatureCard {
        switch self {
        case .random: FeatureCard(L10n.text("随机歌曲"), L10n.text("老虎机式随机抽曲"), "dice.fill", [.purple, .pink])
        case .recommendation: FeatureCard(L10n.text("吃分推荐"), L10n.text("定数拟合分析"), "sparkles", [.orange, .red])
        case .scores: FeatureCard(L10n.text("成绩查询"), L10n.text("浏览全部成绩"), "list.bullet.rectangle.portrait.fill", [.indigo, .purple])
        case .constants: FeatureCard(L10n.text("定数表"), L10n.text("生成并分享定数表图片"), "square.and.arrow.up.on.square.fill", [.pink, .orange])
        case .overPower: FeatureCard("OVER POWER", L10n.text("查看全曲与新曲进度"), "bolt.fill", [.orange, .yellow])
        case .plate: FeatureCard(L10n.text("牌子进度"), L10n.text("查看各版本牌子获取进度"), "chart.bar.xaxis", [.green, .blue])
        case .dan: FeatureCard(L10n.text("段位认定"), L10n.text("查看各版本段位考核曲目"), "checkmark.seal.fill", [.red, .orange])
        case .community: FeatureCard(L10n.text("社区别名"), L10n.text("浏览公示中的别名并支持/反对"), "person.3.sequence.fill", [.teal, .green])
        case .collections: FeatureCard(L10n.text("收藏夹"), L10n.text("按谱面整理自定义收藏"), "rectangle.stack.fill", [.orange, .green])
        case .collectibles: FeatureCard(L10n.text("收藏品查询"), L10n.text("按名称或 ID 查找称号、头像、姓名框等"), "rectangle.stack.badge.person.crop.fill", [.cyan, .indigo])
        }
    }
}
