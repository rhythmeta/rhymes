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
        Credit("charaDiana", "CD", .pink, "感谢你对 rhymes 的支持！"),
        Credit("Keritial", "K", .purple, "感谢你对 rhymes 的支持！", "https://github.com/Keritial", 50075277),
        Credit("水鱼查分器", "DF", .blue, "Diving Fish 提供查分与社区数据", "https://www.diving-fish.com/", 19224513),
        Credit("落雪咖啡屋", "LX", .cyan, "LXNS 提供曲库、别名与成绩服务", "https://maimai.lxns.net/", 63868458),
        Credit("arcade-songs", "AS", .teal, "提供曲目数据", "https://arcade-songs.zetaraku.dev/", 9212875),
        Credit("ADX / adx-dl", "ADX", .orange, "提供谱面资源目录，元数据采用 CC BY 4.0",
               "https://github.com/AdingApkgg/adx-dl", 119665355),
        Credit("gekichumai/dxrating", "DX", .green, "提供曲目与定数元数据", "https://github.com/gekichumai/dxrating", 157958907),
        Credit("OTOGE DB", "DB", .indigo, "提供 CHUNITHM 谱面资料", "https://github.com/zvuc/otoge-db", 2870726),
        Credit("Otogame", "OG", .purple, "提供成绩与游玩记录服务", "https://u.otogame.net"),
        Credit("chusearchsong", "CS", .orange, "提供华立授权捕获实现 wahlap_proxy，源自 MaiproberPlus",
               "https://github.com/k4641321/chusearchsong_flutter", 74849935),
        Credit("玩家与贡献者", "♥", .red, "感谢所有提供标注、测试、反馈和资金支持的朋友！")
    ]
}
