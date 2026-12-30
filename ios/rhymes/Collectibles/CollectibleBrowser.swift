import Shared
import SwiftUI

extension Collectible {
    var displayName: String {
        !isTitle && name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "未命名" : name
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
        let key = chuni ? "chunithm.collectibles." : "collectibles."
        _kind = AppStorage(wrappedValue: chuni ? "trophy" : "title", key + "kind")
        _text = AppStorage(wrappedValue: "", key + "query")
        _rarity = AppStorage(wrappedValue: "", key + "rarity")
        _byName = AppStorage(wrappedValue: false, key + "byName")
        _ascending = AppStorage(wrappedValue: false, key + "ascending")
    }

    private static let chuniCategories = [("trophy", "称号"), ("namePlate", "姓名框"), ("characters", "角色"),
                                          ("avatarAccessory", "虚拟形象配饰"), ("mapIcon", "地图图标"),
                                          ("systemVoice", "系统语音"), ("uiframe", "界面边框")]
    private static let chuniTiers = [("", "全部"), ("normal", "普通"), ("aj", "AJ"),
                                     ("character", "角色"), ("version", "版本"), ("other", "其他")]
    private var categories: [(String, String)] { chuni ? Self.chuniCategories : Self.categories }
    @State private var loaded = false
    @State private var results: [Collectible]?
    private static let categories = [("title", "称号"), ("icon", "头像"), ("plate", "姓名框"),
                                     ("frame", "背景"), ("chara", "旅行伙伴"), ("partner", "搭档")]
    private static let tiers = [("", "全部"), ("Normal", "普通"), ("Bronze", "铜"),
                                ("Silver", "银"), ("Gold", "金"), ("Rainbow", "彩虹")]
    static func tier(_ rarity: String?) -> String {
        tiers.first { $0.0 == rarity }?.1 ?? "普通"
    }

    var body: some View {
        let data = store.state(player.game)
        Group {
            if chuni {
                if let index = store.chuniCollection.index {
                    browser(data.catalog, index: index).id(ObjectIdentifier(index))
                } else {
                    ProgressView("正在读取收藏品")
                }
            } else if let catalog = data.catalog, IosCollectibles.shared.hasItems(catalog: catalog) {
                browser(catalog).id(ObjectIdentifier(catalog))
            } else if data.status?.busy == true {
                ProgressView("正在读取曲库")
            } else {
                ContentUnavailableView {
                    Label("请先下载或更新 maimai 曲库", systemImage: "square.stack")
                } actions: {
                    NavigationLink("静态数据") { StaticDataPage() }.buttonStyle(.borderedProminent)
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
                Menu("排序", systemImage: "arrow.up.arrow.down") {
                    Picker("排序方式", selection: $byName) {
                        Text("ID").tag(false)
                        Text("名称").tag(true)
                    }
                    Divider()
                    Button(ascending ? "升序" : "降序", systemImage: ascending ? "arrow.up" : "arrow.down") {
                        ascending.toggle()
                    }
                }.tint(.primary)
                Menu("收藏品分类", systemImage: "square.3.layers.3d") {
                    Picker("收藏品分类", selection: $kind) {
                        ForEach(categories, id: \.0) { Text($0.1).tag($0.0) }
                    }
                }.tint(.primary)
            }
        }
        .onChange(of: kind) { rarity = "" }
    }

    private func browser(_ catalog: InstalledCatalog?, index: IosChuniIndex? = nil) -> some View {
        let query = CollectibleQuery(kind: kind, text: text, rarity: rarity.isEmpty ? nil : rarity,
                                     byName: byName, ascending: ascending)
        let category = categories.first { $0.0 == kind }?.1 ?? ""
        let wide = ["title", "plate", "frame", "trophy", "namePlate", "uiframe"].contains(kind)
        return ScrollViewReader { proxy in
            ScrollView {
                VStack(alignment: .leading, spacing: PageTabLayout.spacing) {
                    if chuni && store.chuniCollection.failed {
                        Button("收藏品更新失败，点击重试") {
                            Task { await store.chuniCollection.load(store.updates.chuniCollectibles) }
                        }.font(.subheadline)
                    }
                    if kind == "trophy" || kind == "title" {
                        Picker(chuni ? "称号分类" : "稀有度", selection: $rarity) {
                            ForEach(chuni ? Self.chuniTiers : Self.tiers, id: \.0) { tier in
                                Text(tier.1).tag(tier.0)
                            }
                        }.pickerStyle(.segmented)
                    }
                    VStack(alignment: .leading, spacing: 12) {
                        if let results {
                            Text("\(category) · 共 \(results.count) 件").font(.footnote).foregroundStyle(.secondary)
                            if results.isEmpty {
                                ContentUnavailableView("没有匹配的收藏品", systemImage: "magnifyingglass")
                            } else {
                                LazyVGrid(columns: [GridItem(.adaptive(minimum: wide ? 300 : 98), spacing: 10)], spacing: 10) {
                                    ForEach(results, id: \.key) { item in
                                        NavigationLink {
                                            CollectibleDetail(player: player, catalog: catalog, item: item)
                                        } label: {
                                            VStack(alignment: .leading, spacing: 5) {
                                                if item.isTitle {
                                                    TitleRibbon(item: item)
                                                } else {
                                                    CollectibleArtwork(item: item)
                                                    Text(item.displayName).font(.subheadline).lineLimit(1)
                                                }
                                                Text(verbatim: "ID \(item.id)").font(.footnote).foregroundStyle(.secondary)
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
            .task(id: query) {
                if results?.first?.kind != kind { results = nil }
                guard let matches = try? await IosCollectibles.shared.search(catalog: catalog, index: index, query: query),
                      !Task.isCancelled else { return }
                results = matches
            }
        }
        .searchable(text: $text, placement: .navigationBarDrawer(displayMode: .always), prompt: "搜索名称、说明、获取条件或 ID")
    }
}
