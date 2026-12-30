import SwiftUI

struct Credit: Identifiable {
    let name: String
    let initials: String
    let detail: String
    let url: URL?
    let avatarID: Int?
    let color: Color
    var id: String { name }

    private init(_ name: String, _ initials: String, _ color: Color, _ detail: String,
                 _ link: String? = nil, _ avatarID: Int? = nil) {
        self.name = name
        self.initials = initials
        self.color = color
        self.detail = detail
        self.url = link.flatMap { URL(string: $0) }
        self.avatarID = avatarID
    }

    static let all = [
        Credit("charaDiana", "CD", .pink, L10n.text("感谢你对 rhymes 的支持！")),
        Credit("Keritial", "K", .purple, L10n.text("感谢你对 rhymes 的支持！"), "https://github.com/Keritial", 50075277),
        Credit(L10n.text("水鱼查分器"), "DF", .blue, L10n.text("Diving Fish 提供查分与社区数据"), "https://www.diving-fish.com/", 19224513),
        Credit(L10n.text("落雪咖啡屋"), "LX", .cyan, L10n.text("LXNS 提供曲库、别名与成绩服务"), "https://maimai.lxns.net/", 63868458),
        Credit("arcade-songs", "AS", .teal, L10n.text("提供曲目数据"), "https://arcade-songs.zetaraku.dev/", 9212875),
        Credit("ADX / adx-dl", "ADX", .orange, L10n.text("提供谱面资源目录，元数据采用 CC BY 4.0"),
               "https://github.com/AdingApkgg/adx-dl", 119665355),
        Credit("gekichumai/dxrating", "DX", .green, L10n.text("提供曲目与定数元数据"), "https://github.com/gekichumai/dxrating", 157958907),
        Credit("OTOGE DB", "DB", .indigo, L10n.text("提供 CHUNITHM 谱面资料"), "https://github.com/zvuc/otoge-db", 2870726),
        Credit("Otogame", "OG", .purple, L10n.text("提供成绩与游玩记录服务"), "https://u.otogame.net"),
        Credit("chusearchsong", "CS", .orange, L10n.text("提供华立授权捕获实现 wahlap_proxy，源自 MaiproberPlus"),
               "https://github.com/k4641321/chusearchsong_flutter", 74849935),
        Credit(L10n.text("玩家与贡献者"), "♥", .red, L10n.text("感谢所有提供标注、测试、反馈和资金支持的朋友！"))
    ]
}
