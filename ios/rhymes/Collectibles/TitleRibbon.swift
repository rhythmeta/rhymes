import Shared
import SwiftUI

struct TitleRibbon: View {
    let game: Game
    let item: Collectible
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var typeSize
    @ScaledMetric(relativeTo: .body) private var height = 34.0

    var body: some View {
        if item.kind == "trophy" {
            ChuniTitleRibbon(item: item, text: item.name)
        } else if game == .ongeki {
            ongekiRibbon
        } else {
            maiRibbon
        }
    }

    private var ongekiRibbon: some View {
        let background = switch item.rare {
        case "Silver": "og_title_silver"
        case "Gold": "og_title_gold"
        case "Platinum": "og_title_platinum"
        case "Rainbow": "og_title_rainbow"
        default: "og_title_normal"
        }
        return Image(background, bundle: .main).renderingMode(.original).resizable()
            .aspectRatio(392 / (item.rare == "Rainbow" ? 58.0 : 60.0), contentMode: .fit)
            .overlay {
                GeometryReader { proxy in
                    let unit = proxy.size.width / 392
                    let font = Font.system(size: unit * 24, weight: .bold, design: .rounded)
                    let ink = Color(hex: "222335")
                    Group {
                        if reduceMotion || typeSize.isAccessibilitySize {
                            Text(verbatim: item.name).font(font).foregroundStyle(ink)
                                .lineLimit(2).minimumScaleFactor(0.45).multilineTextAlignment(.center)
                        } else {
                            MarqueeText(text: item.name, font: font, fontWeight: .bold, color: ink, alignment: .center)
                        }
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .padding(.horizontal, 18 * unit)
                    .padding(.vertical, 10 * unit)
                }
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(item.name)
            .accessibilityValue(Text(CollectibleBrowser.tier(item.rare)))
    }

    private var maiRibbon: some View {
        let palette = TitleRibbonPalette.palette(for: item.rare)
        let unit = height / 25
        return Group {
            if reduceMotion || typeSize.isAccessibilitySize {
                Text(item.displayName).font(.body.bold()).multilineTextAlignment(.center)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.vertical, unit * 3)
            } else {
                MarqueeText(text: item.displayName, font: .body, fontWeight: .bold, color: .white, alignment: .center)
                    .frame(height: unit * 18)
            }
        }
        .foregroundStyle(.white)
        .textRenderer(TitleOutlineRenderer(radius: 1.05 * unit))
        .padding(.horizontal)
        .frame(maxWidth: .infinity, minHeight: unit * 18)
        .background(palette.face, in: .capsule)
        .padding(unit * 2)
        .background(palette.rim, in: .capsule)
        .padding(.bottom, unit * 3)
        .background(palette.shadow, in: .capsule)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(item.displayName)
        .accessibilityValue(Text(CollectibleBrowser.tier(item.rare)))
    }
}
