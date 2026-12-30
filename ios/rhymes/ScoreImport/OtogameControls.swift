import Shared
import SwiftUI

struct OtogameControls: View {
    let session: ScoreImportSession
    let otogame: OtogameSession
    let player: Profile
    let catalog: InstalledCatalog
    @Environment(AppStore.self) private var store
    @Binding var loginGame: Game?
    @State private var confirm = false

    var body: some View {
        Section {
            if otogame.connected {
                HStack(spacing: 12) {
                    ImportIcon(symbol: "checkmark.shield.fill", tint: .green)
                    Text("已登录 Otogame")
                }
                ImportActionRow(title: L10n.text("同步游玩记录"), symbol: "arrow.triangle.2.circlepath", tint: .blue) {
                    session.start(player, catalog: catalog, store: store)
                }
            } else {
                ImportActionRow(title: L10n.text("登录 Otogame"), symbol: "person.crop.circle.badge.checkmark",
                                tint: .orange, opensBrowser: true) {
                    otogame.open(player.game)
                    loginGame = player.game
                }
            }
        } header: { Text("登录与同步") } footer: {
            Text("日服档案共用临时会话，退出应用或断开连接后需要重新登录。")
        }
        if otogame.connected {
            Section {
                Button("断开连接", role: .destructive) { confirm = true }
            }.alert("断开 Otogame 连接？", isPresented: $confirm) {
                Button("取消", role: .cancel) {}
                Button("断开连接", role: .destructive) { session.disconnect(player) }
            } message: { Text("本机所有日服档案都需要重新登录，已导入的成绩不会被删除。") }
        }
    }
}
