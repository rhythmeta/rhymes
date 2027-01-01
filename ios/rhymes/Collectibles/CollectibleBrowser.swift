import Shared
import SwiftUI

extension Collectible {
    var displayName: String {
        !isTitle && name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? L10n.text("未命名") : name
    }
}

struct CollectibleBrowser: View {
    @Environment(AppStore.self) private var store
    let player: Profile
    private var chuni: Bool { player.game == .chunithm }
    @AppStorage private var kind: String
    @AppStorage private var text: String
    @AppStorage private var rarity: String
    @AppStorage private var byName: Bool
    @AppStorage private var ascending: Bool

    init(player: Profile) {
        self.player = player
        let chuni = player.game == .chunithm
        let key = player.game == .ongeki ? "ongeki.collectibles." : (chuni ? "chunithm.collectibles." : "collectibles.")
        _kind = AppStorage(wrappedValue: player.game == .ongeki ? "card" : (chuni ? "trophy" : "title"), key + "kind")
        _text = AppStorage(wrappedValue: "", key + "query")
        _rarity = AppStorage(wrappedValue: "", key + "rarity")
        _byName = AppStorage(wrappedValue: false, key + "byName")
        _ascending = AppStorage(wrappedValue: false, key + "ascending")
    }

    private static let chuniCategories = [("trophy", L10n.text("称号")), ("namePlate", L10n.text("姓名框")), ("characters", L10n.text("角色")),
                                          ("avatarAccessory", L10n.text("虚拟形象配饰")), ("mapIcon", L10n.text("地图图标")),
                                          ("systemVoice", L10n.text("系统语音")), ("uiframe", L10n.text("界面边框"))]
    private static let chuniTiers = [("", L10n.text("全部")), ("normal", L10n.text("普通")), ("aj", "AJ"),
                                     ("character", L10n.text("角色")), ("version", L10n.text("版本")), ("other", L10n.text("其他"))]
    private var categories: [(String, String)] {
        if player.game == .ongeki {
            return [("card", L10n.text("卡片")), ("title", L10n.text("称号")), ("ogPlate", L10n.text("姓名框")),
                    ("costume", L10n.text("服装")), ("attachment", L10n.text("配饰")), ("navVoice", L10n.text("系统语音")),
                    ("profileVoice", L10n.text("资料语音"))]
        }
        return chuni ? Self.chuniCategories : Self.categories
    }

    private var rarityOptions: [(String, String)] {
        if kind == "card" { return [("", L10n.text("全部"))] + ["N", "R", "SR", "SR+", "SSR"].map { ($0, $0) } }
        if player.game == .ongeki {
            var options = Self.tiers.filter { $0.0 != "Bronze" }
            options.insert(("Platinum", L10n.text("白金")), at: 3)
            return options
        }
        return chuni ? Self.chuniTiers : Self.tiers
    }
    @State private var loaded = false
    @State private var results: [Collectible]?
    private static let categories = [("title", L10n.text("称号")), ("icon", L10n.text("头像")), ("plate", L10n.text("姓名框")),
                                     ("frame", L10n.text("背景")), ("chara", L10n.text("旅行伙伴")), ("partner", L10n.text("搭档"))]
    private static let tiers = [("", L10n.text("全部")), ("Normal", L10n.text("普通")), ("Bronze", L10n.text("铜")),
                                ("Silver", L10n.text("银")), ("Gold", L10n.text("金")), ("Rainbow", L10n.text("彩虹"))]
    static func tier(_ rarity: String?) -> String {
        tiers.first { $0.0 == rarity }?.1 ?? L10n.text("普通")
    }

    var body: some View {
        let data = store.state(player.game)
        Group {
            if chuni {
                if let index = store.chuniCollection.index {
                    browser(data.catalog, index: index)
                } else {
                    ProgressView(L10n.text("正在读取收藏品"))
                }
            } else if let catalog = data.catalog, IosCollectibles.shared.hasItems(catalog: catalog) {
                browser(catalog).id(ObjectIdentifier(catalog))
            } else if data.status?.busy == true {
                ProgressView(L10n.text("正在读取曲库"))
            } else {
                ContentUnavailableView {
                    Label(player.game == .ongeki ? L10n.text("请先下载或更新 ONGEKI 曲库") : L10n.text("请先下载或更新 maimai 曲库"), systemImage: "square.stack")
                } actions: {
                    NavigationLink(L10n.text("静态数据")) { StaticDataPage() }.buttonStyle(.borderedProminent)
                }
            }
        }
        .task {
            if chuni && !loaded {
                await store.chuniCollection.load(store.updates.chuniCollectibles)
                loaded = !Task.isCancelled
            }
        }
        .navigationTitle("收藏品查询")
        .navigationBarTitleDisplayMode(.large)
        .toolbar {
            ToolbarItemGroup(placement: .topBarTrailing) {
                Menu(L10n.text("排序"), systemImage: "arrow.up.arrow.down") {
                    Picker("排序方式", selection: $byName) {
                        Text("ID").tag(false)
                        Text("名称").tag(true)
                    }
                    Divider()
                    Button(ascending ? L10n.text("升序") : L10n.text("降序"), systemImage: ascending ? "arrow.up" : "arrow.down") {
                        ascending.toggle()
                    }
                }.tint(.primary)
                Menu(L10n.text("收藏品分类"), systemImage: "square.3.layers.3d") {
                    Picker("收藏品分类", selection: $kind) {
                        ForEach(categories, id: \.0) { Text($0.1).tag($0.0) }
                    }
                }.tint(.primary)
            }
        }
        .onChange(of: kind) { rarity = "" }
    }

    private struct SearchRequest: Equatable {
        let query: CollectibleQuery
        let index: ObjectIdentifier?
    }

    private func browser(_ catalog: InstalledCatalog?, index: IosChuniIndex? = nil) -> some View {
        let query = CollectibleQuery(kind: kind, text: text, rarity: rarity.isEmpty ? nil : rarity,
                                     byName: byName, ascending: ascending)
        let category = categories.first { $0.0 == kind }?.1 ?? ""
        let wide = ["ogPlate", "profileVoice", "costume", "title", "plate", "frame", "trophy", "namePlate", "uiframe"].contains(kind)
        return ScrollViewReader { proxy in
            ScrollView {
                VStack(alignment: .leading, spacing: PageTabLayout.spacing) {
                    if chuni && store.chuniCollection.failed {
                        Button("收藏品更新失败，点击重试") {
                            Task { await store.chuniCollection.load(store.updates.chuniCollectibles) }
                        }.font(.subheadline)
                    }
                    if kind == "trophy" || kind == "title" || kind == "card" {
                        Picker(chuni ? L10n.text("称号分类") : L10n.text("稀有度"), selection: $rarity) {
                            ForEach(rarityOptions, id: \.0) { tier in
                                Text(tier.1).tag(tier.0)
                            }
                        }.pickerStyle(.segmented)
                    }
                    VStack(alignment: .leading, spacing: 12) {
                        if let results {
                            Text(L10n.format("@1 · 共 @2 件", "\(category)", "\(results.count)")).font(.footnote).foregroundStyle(.secondary)
                            if results.isEmpty {
                                ContentUnavailableView(L10n.text("没有匹配的收藏品"), systemImage: "magnifyingglass")
                            } else {
                                LazyVGrid(columns: [GridItem(.adaptive(minimum: wide ? 300 : 98), spacing: 10)], spacing: 10) {
                                    ForEach(results, id: \.key) { item in
                                        NavigationLink {
                                            CollectibleDetail(player: player, catalog: catalog, item: item)
                                        } label: {
                                            VStack(alignment: .leading, spacing: 5) {
                                                if item.isTitle {
                                                    TitleRibbon(game: player.game, item: item)
                                                } else {
                                                    if !item.textOnly { CollectibleArtwork(item: item) }
                                                    Text(item.displayName).font(.subheadline).lineLimit(item.textOnly || item.card != nil ? 2 : 1)
                                                }
                                                Text(verbatim: item.idLabel).font(.footnote).foregroundStyle(.secondary)
                                            }
                                            .padding(10).frame(maxWidth: .infinity, alignment: .leading)
                                            .background(Color(.secondarySystemGroupedBackground), in: .rect(cornerRadius: 16))
                                        }.buttonStyle(.plain)
                                    }
                                }
                            }
                        } else {
                            ProgressView().frame(maxWidth: .infinity)
                        }
                    }
                }
                .padding([.horizontal, .bottom], 16)
                .padding(.top, ["title", "trophy"].contains(kind) ? PageTabLayout.spacing : 16)
                .id("top")
            }
            .scrollDismissesKeyboard(.immediately)
            .background(Color(.systemGroupedBackground))
            .onChange(of: query) { proxy.scrollTo("top", anchor: .top) }
            .task(id: SearchRequest(query: query, index: index.map(ObjectIdentifier.init))) {
                if results?.first?.kind != kind { results = nil }
                guard let matches = try? await IosCollectibles.shared.search(catalog: catalog, index: index, query: query),
                      !Task.isCancelled else { return }
                results = matches
            }
        }
        .searchable(text: $text, placement: .navigationBarDrawer(displayMode: .always), prompt: L10n.text("搜索名称、说明、获取条件或 ID"))
    }
}
