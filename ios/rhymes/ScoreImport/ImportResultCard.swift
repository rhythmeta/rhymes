import Shared
import SwiftUI

enum ImportNotice {
    case failure(String)
    case result(ImportSummary, Profile, ScoreImportSession.Provider, Int32)
}

struct ImportResultCard: View {
    let notice: ImportNotice
    let cabinet: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            switch notice {
            case .failure(let message):
                header(cabinet ? cabinetText("failed") : "操作失败", message, icon: "exclamationmark.circle", color: .red)
            case .result(let summary, let profile, let source, let ratings):
                header(title(summary, source, ratings), "\(profile.name) · \(profile.game.label) · \(profile.server.label)",
                       icon: summary.updated > 0 || ratings > 0 ? "checkmark.circle" : "info.circle", color: .accentColor)
                let showMatched = source == .astro || source == .archive
                let showDuplicates = source == .otogame || source == .archive
                HStack {
                    metric(showMatched ? "读取" : (cabinet ? cabinetText("fetch") : "获取"), summary.fetched)
                    if showMatched { metric("匹配", summary.fetched - summary.skipped) }
                    metric((cabinet ? cabinetText("update") : "更新"), summary.updated, highlight: summary.updated > 0)
                    if showDuplicates { metric("重复", summary.fetched - summary.skipped - summary.updated) }
                    metric(showDuplicates ? "未匹配" : (cabinet ? cabinetText("skip") : "跳过"), summary.skipped)
                }
                if ratings > 0 {
                    Text("DX Pass 另更新了 \(ratings) 张谱面的最佳成绩。").font(.footnote).foregroundStyle(.secondary)
                }
                if summary.skipped > 0 {
                    Text((cabinet ? cabinetText("partial") : "部分成绩无效或未匹配到谱面，请检查曲库是否为最新版本。"))
                        .font(.footnote).foregroundStyle(.secondary)
                }
            }
        }.padding(.vertical, 4)
    }

    private func title(_ summary: ImportSummary, _ source: ScoreImportSession.Provider, _ ratings: Int32) -> String {
        if cabinet {
            if summary.updated > 0 { return cabinetText("complete") }
            if summary.fetched == 0 { return cabinetText("empty") }
            return cabinetText(summary.skipped == summary.fetched ? "unmatched" : "unchanged")
        }
        if source == .otogame {
            if summary.updated > 0 { return "游玩记录已导入" }
            if ratings > 0 { return "最佳成绩已更新" }
            return summary.skipped > 0 && summary.skipped == summary.fetched ? "未匹配到谱面" : "没有新的游玩记录"
        }
        if source == .astro && summary.fetched == 0 { return "存档中没有已玩成绩" }
        if summary.updated > 0 { return "导入完成" }
        if summary.fetched == 0 { return "未获取到成绩" }
        return summary.skipped == summary.fetched ? "未匹配到谱面" : "没有新成绩"
    }

    private func header(_ title: String, _ message: String, icon: String, color: Color) -> some View {
        HStack(spacing: 10) {
            Image(systemName: icon).font(.title2).foregroundStyle(color)
            VStack(alignment: .leading, spacing: 3) {
                Text(title).font(.headline)
                Text(message).textSelection(.enabled).font(.footnote).foregroundStyle(.secondary)
            }
        }.accessibilityElement(children: .combine)
    }

    private func metric(_ label: String, _ count: Int32, highlight: Bool = false) -> some View {
        VStack(spacing: 2) {
            Text(String(count)).font(.title3.weight(.semibold)).monospacedDigit()
                .foregroundStyle(highlight ? Color.accentColor : .primary)
            Text(label).font(.footnote).foregroundStyle(.secondary)
        }.frame(maxWidth: .infinity).accessibilityElement(children: .combine)
    }
}
