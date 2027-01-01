import Shared
import SwiftUI

struct PlateSummary: View {
    @Environment(AppStore.self) private var store
    let player: Profile
    let catalog: InstalledCatalog
    let group: PlateGroup
    let selection: PlateSelection
    let progress: IosPlateProgress
    @Environment(\.dynamicTypeSize) private var typeSize

    private func title(_ version: String) -> String {
        if player.game == .ongeki { return group.prefix }
        let label = selection.goal.label
        if player.game == .maimai { return group.prefix + L10n.gameLabel(label) }
        return selection.goal == .forever ? version + " " + label : label + " of " + version
    }

    private var subtitle: String {
        let difficulty = PlateSelection.label(selection.goal == .forever ? "" : selection.difficulty)
        return [player.game == .chunithm ? nil : group.displayName, difficulty, selection.goal.localizedRequirement]
            .compactMap { $0 }.joined(separator: " · ")
    }

    var body: some View {
        let fraction = progress.total > 0 ? Double(progress.completed) / Double(progress.total) : 0
        let accent = selection.goal.accent
        let layout = typeSize.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading))
            : AnyLayout(HStackLayout(spacing: 12))
        VStack(alignment: .leading, spacing: 14) {
            layout {
                VStack(alignment: .leading, spacing: 4) {
                    Text(title(group.displayName)).font(.title3.bold())
                    Text(subtitle).font(.footnote).foregroundStyle(.secondary)
                }.frame(maxWidth: .infinity, alignment: .leading)
                Text("\(Int(fraction * 100))%").font(.headline.monospacedDigit()).foregroundStyle(accent)
                    .padding(.horizontal, 12).padding(.vertical, 6)
                    .background(accent.opacity(0.12), in: .capsule).fixedSize()
            }
            if group.useRefreshPreview {
                // Only the top and bottom strips of the 260 × 364 announcement are plate art.
                VStack(spacing: 5) {
                    previewStrip(height: 37, alignment: .top)
                    previewStrip(height: 29, alignment: .bottom)
                }.accessibilityHidden(true)
            } else if let plate = player.game == .chunithm ? store.chuniCollection.index?.trophy(name: title(group.name)) : (group.specialPlate ?? progress.plate) {
                NavigationLink {
                    CollectibleDetail(player: player, catalog: catalog, item: plate)
                } label: {
                    if plate.isTitle { TitleRibbon(game: player.game, item: plate) }
                    else { CollectibleArtwork(item: plate).clipShape(.rect(cornerRadius: 9)) }
                }.buttonStyle(.plain).accessibilityLabel(plate.name)
            }
            ProgressView(value: fraction).tint(accent)
            layout {
                metric(L10n.text("已完成"), progress.completed, tint: accent)
                metric(L10n.text("未完成"), progress.total - progress.completed)
                metric(L10n.text("总谱面"), progress.total)
            }
        }
        .padding(16)
        .background(Color(.secondarySystemGroupedBackground), in: .rect(cornerRadius: 20))
    }

    private func previewStrip(height: CGFloat, alignment: Alignment) -> some View {
        Color.clear.aspectRatio(260 / height, contentMode: .fit)
            .overlay(alignment: alignment) {
                Image("og_plate_refresh", bundle: .main).resizable().scaledToFill()
            }.clipped()
    }

    private func metric(_ label: String, _ value: Int32, tint: Color = .primary) -> some View {
        VStack(spacing: 4) {
            Text(String(value)).font(.title3.bold().monospacedDigit()).foregroundStyle(tint)
            Text(label).font(.footnote).foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .combine)
    }
}
