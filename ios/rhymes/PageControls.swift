import SwiftUI

struct PageControls: View {
    @Binding var page: Int
    let totalPages: Int

    var body: some View {
        let validPage = min(max(1, page), totalPages)
        HStack(spacing: 12) {
            arrow("上一页", "chevron.left", to: validPage - 1)
            Menu {
                Picker("\(validPage) / \(totalPages)", selection: $page) {
                    ForEach(1...totalPages, id: \.self) { number in Text("\(number)").tag(number) }
                }
            } label: {
                Text("\(validPage) / \(totalPages)").font(.caption.monospaced().bold()).foregroundStyle(.primary)
                    .padding(.horizontal, 16).padding(.vertical, 6).background(.primary.opacity(0.05), in: .capsule)
            }
            arrow("下一页", "chevron.right", to: validPage + 1)
        }.font(.subheadline.bold()).buttonStyle(.plain)
    }

    private func arrow(_ title: LocalizedStringKey, _ symbol: String, to destination: Int) -> some View {
        Button { page = destination } label: {
            Label(title, systemImage: symbol).labelStyle(.iconOnly)
                .frame(width: 44, height: 44).contentShape(.rect)
        }
        .disabled(destination < 1 || destination > totalPages)
    }
}
