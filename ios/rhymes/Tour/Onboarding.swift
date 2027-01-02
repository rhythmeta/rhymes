import SwiftUI
import Shared

struct Onboarding: View {
    @Environment(AppStore.self) private var store
    @Environment(\.dismiss) private var dismiss
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    var createProfile: (() -> Void)?
    private var needsProfile: Bool { createProfile != nil && store.library?.profiles.isEmpty == true }
    @State private var step = 0
    @State private var demo = 0
    private static let players = [
        Profile(id: "mai", name: "Sora", game: .maimai, server: .intl, title: "maimai DX", gameVersion: nil, avatarFile: nil, sourceId: nil, createdAt: 0, trophyId: nil, previewAppearance: nil, showJapaneseVersions: false, showJapaneseDates: false),
        Profile(id: "chuni", name: "Yuki", game: .chunithm, server: .jp, title: "CHUNITHM", gameVersion: nil, avatarFile: nil, sourceId: nil, createdAt: 0, trophyId: nil, previewAppearance: nil, showJapaneseVersions: false, showJapaneseDates: false),
        Profile(id: "ongeki", name: "Hana", game: .ongeki, server: .jp, title: "ONGEKI", gameVersion: nil, avatarFile: nil, sourceId: nil, createdAt: 0, trophyId: nil, previewAppearance: nil, showJapaneseVersions: false, showJapaneseDates: false)
    ]

    var body: some View {
        // Keep the switcher overlay outside the pager so it covers the entire tour.
        HomeProfileSwitcher(player: Self.players[demo], profiles: Self.players,
                            rating: { profile in
                                switch profile.game {
                                case .maimai: 14852
                                case .chunithm: 15.62
                                case .ongeki: 17.523
                                default: nil
                                }
                            },
                            selectProfile: { player in
                                if let index = Self.players.firstIndex(where: { $0.id == player.id }) { demo = index }
                            }) { card in
            tour(profileCard: card)
        }
    }

    private func tour(profileCard: AnyView) -> some View {
        VStack(spacing: 0) {
            HStack {
                if step > 0 {
                    Button { move(-1) } label: {
                        Image(systemName: "chevron.left").font(.body.weight(.semibold))
                            .frame(width: 44, height: 44).contentShape(.circle)
                    }
                    .glassEffect(.regular.interactive(), in: .circle)
                    .accessibilityLabel("上一步")
                }
                Spacer()
                if !needsProfile || step < 3 {
                    Button(action: finish) {
                        Text(needsProfile ? L10n.text("创建档案") : L10n.text("跳过")).font(.body.weight(.medium))
                            .fixedSize().padding(.horizontal, 16).frame(minHeight: 44).contentShape(.capsule)
                    }.glassEffect(.regular.interactive(), in: .capsule)
                }
            }.buttonStyle(.plain).padding(.horizontal, 16).frame(minHeight: 56)
            TabView(selection: $step) {
                page("rhymes", L10n.text("maimai DX · CHUNITHM · ONGEKI\n在一个应用里查谱面、记成绩、管理档案。")) {
                    Image("Brand").resizable().frame(width: 116, height: 116)
                        .clipShape(.rect(cornerRadius: 27)).shadow(color: .indigo.opacity(0.2), radius: 22, y: 12)
                } content: { EmptyView() }.tag(0)
                page(L10n.text("切档案，换游戏"), L10n.text("每个档案绑定一款游戏和一个服务器。\n点右侧图标或长按卡片，选择另一个档案。")) {
                    profileCard
                }.tag(1)
                FeatureWall(active: step == 2).tag(2)
                page(L10n.text("静态数据"), L10n.text("按需下载，稍后也能在设置中更新。")) {
                    VStack(spacing: 16) {
                        DownloadCards(compact: true)
                    }.multilineTextAlignment(.leading)
                }.tag(3)
            }.tabViewStyle(.page(indexDisplayMode: .never))
            HStack(spacing: 7) {
                ForEach(0..<4) { index in
                    Capsule().fill(index == step ? Color.indigo : .secondary.opacity(0.25))
                        .frame(width: index == step ? 21 : 7, height: 7)
                }
            }.accessibilityElement().accessibilityLabel(L10n.format("第 @1 页，共 4 页", "\(step + 1)"))
            Button {
                if step == 3 { finish() } else { move(1) }
            } label: {
                Text(step < 3 ? L10n.text("继续") : needsProfile ? L10n.text("创建档案") : L10n.text("完成"))
                    .font(.headline).padding(.horizontal, 20).frame(minWidth: 160, minHeight: 54).contentShape(.capsule)
            }
            .buttonStyle(.plain).foregroundStyle(.white)
            .glassEffect(.regular.tint(.indigo).interactive(), in: .capsule)
            .padding(.top, 16).padding(.bottom, 16)
        }
        .background(Color(.systemGroupedBackground).ignoresSafeArea())
        .task(id: step) { if step == 3 { try? await store.updates.checkAll() } }
    }

    private func page<Header: View, Content: View>(_ title: String, _ detail: String,
        @ViewBuilder header: @escaping () -> Header = { EmptyView() }, @ViewBuilder content: @escaping () -> Content) -> some View {
        GeometryReader { proxy in
            ScrollView {
                VStack(spacing: 24) {
                    header()
                    VStack(spacing: 12) {
                        Text(title).font(.system(.largeTitle, design: .rounded, weight: .bold))
                        Text(detail).foregroundStyle(.secondary)
                    }
                    content()
                }.multilineTextAlignment(.center).padding(20).frame(maxWidth: 520, minHeight: proxy.size.height)
                    .frame(maxWidth: .infinity)
            }.scrollBounceBehavior(.basedOnSize)
        }
    }

    private func move(_ delta: Int) { withAnimation(reduceMotion ? nil : .smooth) { step = min(3, max(0, step + delta)) } }
    private func finish() {
        if needsProfile { createProfile?() } else { dismiss() }
    }
}
