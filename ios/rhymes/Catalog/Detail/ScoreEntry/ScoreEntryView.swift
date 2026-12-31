import SwiftUI

struct ScoreEntryView: View {
    let sheet: DetailSheet
    let best: DetailRecord?
    @Environment(AppStore.self) private var store
    @Environment(\.dismiss) private var dismiss
    @State private var draft: ScoreEntryDraft
    @State private var saving = false
    @State private var failed = false
    @State private var focused = false
    @State private var dxFocused = false

    init(sheet: DetailSheet, best: DetailRecord?, initial: ScoreEntryDraft? = nil) {
        self.sheet = sheet
        self.best = best
        _draft = State(initialValue: initial ?? ScoreEntryDraft(sheet: sheet, best: best))
    }

    var body: some View {
        NavigationStack {
            Form {
                Section { ScoreEntryHeader(sheet: sheet) }
                ScoreEntryInputCard(draft: $draft, focused: $focused, dxFocused: $dxFocused)
                Section("状态") {
                    if draft.mai {
                        ScoreEntryStatusMenu(title: "COMBO", symbol: "sparkles",
                            options: ["", "FC", "FC+", "AP", "AP+"], selection: $draft.combo)
                        ScoreEntryStatusMenu(title: "SYNC", symbol: "link",
                            options: ["", "SYNC", "FS", "FS+", "FDX", "FDX+"], selection: $draft.sync)
                    } else if draft.maximum {
                        LabeledContent("COMBO", value: "AB+")
                        LabeledContent("FULL BELL", value: "FB")
                    } else if draft.ongeki {
                        ScoreEntryStatusMenu(title: "COMBO", symbol: "sparkles",
                            options: ["", "FC", "AB"], selection: $draft.combo)
                        ScoreEntryStatusMenu(title: "FULL BELL", symbol: "bell",
                            options: ["", "FB"], selection: $draft.sync)
                    } else {
                        ScoreEntryStatusMenu(title: L10n.text("CLEAR 状态"), symbol: "flag",
                            options: ["CATASTROPHY", "ABSOLUTE", "BRAVE", "HARD", "CLEAR", "FAILED"], selection: $draft.clear)
                        ScoreEntryStatusMenu(title: L10n.text("COMBO 状态"), symbol: "sparkles",
                            options: ["", "AJC", "AJ", "FC"], selection: $draft.combo)
                        ScoreEntryStatusMenu(title: L10n.text("CHAIN 状态"), symbol: "link",
                            options: ["", "彩 FC", "铂 FC", "金 FC"], selection: $draft.sync)
                    }
                }
                if failed {
                    Label("保存失败，请重试。", systemImage: "exclamationmark.circle.fill")
                        .font(.footnote).foregroundStyle(.red)
                }
                if let best { ScoreEntryBestCard(sheet: sheet, best: best) }
            }
            .scrollDismissesKeyboard(.interactively)
            .navigationTitle("score.entry.title").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("取消", systemImage: "xmark") { dismiss() }
                        .labelStyle(.iconOnly).tint(.primary)
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button("保存", systemImage: "checkmark", action: save)
                        .labelStyle(.iconOnly).tint(.primary)
                        .disabled(draft.result == nil)
                        .accessibilityIdentifier("score-entry-save")
                }
                ToolbarItemGroup(placement: .keyboard) {
                    if (draft.mai || draft.ongeki) && focused {
                        Button("score.entry.keyboard.next") {
                            focused = false
                            dxFocused = true
                        }
                    }
                    Spacer()
                    Button("完成", action: dismissKeyboard)
                }
            }
        }
        .disabled(saving)
        .interactiveDismissDisabled(saving)
        .onChange(of: draft) { failed = false }
    }

    private func dismissKeyboard() {
        focused = false
        dxFocused = false
    }

    private func save() {
        guard !saving, let value = draft.result else { return }
        dismissKeyboard()
        saving = true
        Task { [draft] in
            defer { saving = false }
            if await sheet.record(store, value: value, dx: Int(draft.dx) ?? 0,
                                  combo: draft.maximum ? "AB+" : draft.combo,
                                  sync: draft.maximum ? "FB" : draft.sync,
                                  clear: draft.mai || draft.ongeki ? nil : draft.clear,
                                  platinum: Int32(draft.platinum) ?? -1) {
                dismiss()
            } else {
                failed = true
            }
        }
    }
}
