import SwiftUI
import Shared

struct CoverGrid<Item, Header: View, Tile: View>: View {
    let items: [Item]
    let key: KeyPath<Item, String>
    let cover: (Item) -> CatalogSong?
    let catalog: InstalledCatalog
    let game: Game
    @ViewBuilder let header: () -> Header
    @ViewBuilder let tile: (Item, CGFloat, Int) -> Tile
    @State private var headerHeight = 0.0
    @Binding var savedColumns: Int
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var gestureZoom: Double?
    @State private var lastMagnification: Double?
    @State private var offset = 0.0
    @State private var viewport = 800.0
    @State private var width = 400.0
    @State private var anchorIndex: Int?
    @State private var anchorY = 0.0
    @State private var scroll = ScrollPosition()

    private var geometry: CatalogGridGeometry {
        CatalogGridGeometry(width: width, count: items.count, zoom: gestureZoom ?? (savedColumns == 3 ? 1 : 0))
    }

    var body: some View {
        let layout = geometry
        let rows = layout.visibleRows(top: lastMagnification == nil ? offset - headerHeight : targetOffset(layout) - headerHeight, height: viewport)
        ScrollView {
            VStack(spacing: 0) {
                header()
                    .onGeometryChange(for: Double.self) { $0.size.height } action: { headerHeight = $0 }
                ZStack(alignment: .topLeading) {
                    Color.clear
                    let first = min(items.count, rows.lowerBound * layout.columns)
                    let end = min(items.count, rows.upperBound * layout.columns)
                    ForEach(first..<end, id: \.self) { index in
                        let row = index / layout.columns
                        let slot = index % layout.columns + (5 - layout.columns) / 2
                        tile(items[index], layout.baseSize, layout.columns)
                            .id(items[index][keyPath: key])
                            .allowsHitTesting(lastMagnification == nil)
                            .coverSlot(layout, row: row, slot: slot)
                    }
                    if layout.columns == 3 {
                        ForEach(rows, id: \.self) { row in
                            preview(row: row, leading: true, layout: layout)
                            preview(row: row, leading: false, layout: layout)
                        }
                    }
                }
                .frame(height: layout.height, alignment: .topLeading)
                .clipped()
            }
        }
        .contentMargins(.vertical, 0, for: .scrollContent)
        .scrollPosition($scroll)
        .scrollDisabled(lastMagnification != nil)
        .onScrollGeometryChange(for: Double.self) { $0.contentOffset.y + $0.contentInsets.top } action: { _, value in
            offset = max(0, value)
        }
        .onGeometryChange(for: CGSize.self) { $0.size } action: {
            width = max(32, $0.width)
            viewport = $0.height
        }
        .simultaneousGesture(MagnifyGesture().onChanged { value in
            let current = geometry
            if lastMagnification == nil {
                guard !items.isEmpty else { return }
                let focus = offset - headerHeight + value.startAnchor.y * viewport
                let row = min(current.rowCount - 1, max(0, Int(((focus - current.size / 2) / current.pitch).rounded())))
                anchorIndex = offset < 1 ? nil : min(items.count - 1, row * current.columns + current.columns / 2)
                anchorY = headerHeight + current.center(row: row, slot: 2).y - offset
            }
            let pitch = current.pitch * value.magnification / (lastMagnification ?? 1)
            lastMagnification = value.magnification
            gestureZoom = min(1, max(0, (pitch - current.smallPitch) / (current.largePitch - current.smallPitch)))
            scroll.scrollTo(y: targetOffset(geometry))
        }.onEnded { _ in
            savedColumns = geometry.columns
            lastMagnification = nil
            withAnimation(reduceMotion ? nil : .interpolatingSpring(stiffness: 400, damping: 40)) {
                gestureZoom = nil
                scroll.scrollTo(y: targetOffset(geometry))
            }
        })
        .accessibilityAction(named: L10n.text("放大封面")) { savedColumns = 3 }
        .accessibilityAction(named: L10n.text("缩小封面")) { savedColumns = 5 }
        .padding(.horizontal, 16)
    }

    // Keep both outside slots populated without registering duplicate navigation sources.
    private func preview(row: Int, leading: Bool, layout: CatalogGridGeometry) -> some View {
        let start = row * 3
        let index = leading ? start - 1 : start + 3
        let fallback = leading ? min(start + 2, items.count - 1) : start
        let item = items[items.indices.contains(index) ? index : fallback]
        return Group {
            if let song = cover(item) {
                Jacket(song: song, catalog: catalog, game: game, size: layout.baseSize, radius: 0)
            } else { Color.clear }
        }
            .id(item[keyPath: key])
            .coverSlot(layout, row: row, slot: leading ? 0 : 4)
            .allowsHitTesting(false)
            .accessibilityHidden(true)
    }

    private func targetOffset(_ layout: CatalogGridGeometry) -> Double {
        guard let anchorIndex else { return 0 }
        let center = layout.center(row: anchorIndex / layout.columns, slot: 2)
        return max(0, min(headerHeight + layout.height - viewport, headerHeight + center.y - anchorY))
    }
}

private extension View {
    func coverSlot(_ layout: CatalogGridGeometry, row: Int, slot: Int) -> some View {
        frame(width: layout.baseSize, height: layout.baseSize)
            .scaleEffect(layout.size / layout.baseSize)
            .frame(width: layout.size, height: layout.size)
            .clipShape(.rect(cornerRadius: layout.radius))
            .overlay {
                RoundedRectangle(cornerRadius: layout.radius).strokeBorder(.primary.opacity(0.1))
            }
            .position(layout.center(row: row, slot: slot))
    }
}
