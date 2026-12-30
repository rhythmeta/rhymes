import SwiftUI

struct AboutPage: View {
    @State private var replay = false
    @State private var taps = 0
    @State private var lastTap: TimeInterval = 0
    private let project = "https://github.com/rhythmeta/rhymes"

    private static let version: String = {
        let info = Bundle.main.infoDictionary
        let release = info?["CFBundleShortVersionString"] as? String ?? "—"
        let build = info?["CFBundleVersion"] as? String ?? "—"
        return release == build ? "v\(release)" : "v\(release) (\(build))"
    }()

    var body: some View {
        List {
            identity
                .listRowBackground(Color.clear)
                .listRowInsets(EdgeInsets())
            Section("开发者") {
                if let github = URL(string: "https://github.com/Shikochin") {
                    Link(destination: github) {
                        HStack(spacing: 14) {
                            CreditAvatar(initials: "西", avatarID: 60309542, color: .indigo)
                                .frame(width: 56, height: 56)
                            VStack(alignment: .leading, spacing: 3) {
                                Text("西宮 缄").font(.headline)
                                Text(verbatim: "@Shikochin").font(.subheadline).foregroundStyle(.secondary)
                            }
                            Spacer()
                            Image(systemName: "arrow.up.right").foregroundStyle(.secondary)
                        }.padding(.vertical, 3).contentShape(.rect)
                    }.buttonStyle(.plain).accessibilityHint("打开 GitHub 主页")
                }
            }
            Section("项目") {
                if let repo = URL(string: project) {
                    Link(destination: repo) {
                        HStack {
                            SettingsRowLabel(title: L10n.text("GitHub 仓库"), icon: "chevron.left.forwardslash.chevron.right",
                                             color: .gray, subtitle: "rhythmeta/rhymes")
                            Spacer()
                            Image(systemName: "arrow.up.right").foregroundStyle(.secondary)
                        }.contentShape(.rect)
                    }.buttonStyle(.plain)
                }
                NavigationLink { LicensePage() } label: {
                    SettingsRowLabel(title: L10n.text("开源许可"), icon: "doc.text.fill", color: .teal,
                                     subtitle: L10n.text("rhymes 和第三方依赖的许可协议"))
                }
            }
            Section("鸣谢") {
                ForEach(Credit.all) { credit in
                    CreditRow(credit: credit)
                }
            }
        }
        .listStyle(.insetGrouped)
        .navigationTitle("关于")
        .navigationBarTitleDisplayMode(.large)
        .fullScreenCover(isPresented: $replay) { Onboarding() }
    }

    private var identity: some View {
        VStack(spacing: 10) {
            VStack(spacing: 12) {
                Image("Brand").resizable().frame(width: 100, height: 100)
                    .clipShape(.rect(cornerRadius: 23))
                    .shadow(color: .indigo.opacity(0.2), radius: 15, y: 8)
                    .accessibilityHidden(true)
                Text("rhymes").font(.largeTitle.bold())
            }
            .contentShape(.rect)
            .onTapGesture {
                let now = ProcessInfo.processInfo.systemUptime
                taps = now - lastTap > 0.7 ? 1 : taps + 1
                lastTap = now
                if taps == 5 {
                    taps = 0
                    replay = true
                }
            }
            .accessibilityAction(named: L10n.text("重新查看引导")) { replay = true }
            Text(Self.version).font(.caption.weight(.semibold).monospacedDigit())
                .foregroundStyle(.white).padding(.horizontal, 12).padding(.vertical, 5)
                .background(Color.indigo, in: .capsule)
            Text("maimai DX 与 CHUNITHM 的随身助手")
                .font(.subheadline).foregroundStyle(.secondary).padding(.top, 4)
            if let history = URL(string: project + "/commits/main/ios/") {
                Link(destination: history) {
                    Label("查看更新记录", systemImage: "clock.arrow.circlepath")
                        .font(.subheadline.weight(.medium)).padding(.horizontal, 6)
                }.buttonStyle(.bordered).buttonBorderShape(.capsule)
            }
        }
        .multilineTextAlignment(.center)
        .frame(maxWidth: .infinity)
        .padding(.vertical, 10)
    }
}
