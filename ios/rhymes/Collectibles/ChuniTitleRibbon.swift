import Shared
import SwiftUI

struct ChuniTitleRibbon: View {
    let item: Collectible?
    let text: String
    var preview = false
    @State private var picture: CGImage?

    // Rows in the play.cha title atlas use a three-pixel gutter.
    private static let frames: [CGImage?] = {
        let atlas = UIImage(named: "ChuniTitleFrames")?.cgImage
        return (0...12).map { atlas?.cropping(to: CGRect(x: 0, y: $0 * 75, width: 608, height: 72)) }
    }()

    private var rarity: Int { Int(item?.rare ?? "") ?? 0 }
    private var frame: CGImage? {
        switch rarity {
        case 4: ChuniAJFrame.expert
        case 6: ChuniAJFrame.master
        default: Self.frames[row]
        }
    }

    private var row: Int {
        switch rarity {
        case 1, 2: rarity
        case 3: 3
        case 5, 13: 4
        case 7, 14: 5
        case 9...11: rarity - 3
        case 15...17: rarity - 6
        case 8: 12
        default: 0
        }
    }

    var body: some View {
        Color.clear.aspectRatio(preview || picture != nil ? 608 / 72 : 400 / 42, contentMode: .fit)
            .overlay {
                GeometryReader { proxy in
                    let unit = proxy.size.width / 400
                    ZStack {
                        if let image = picture ?? frame {
                            Image(decorative: image, scale: 1).resizable()
                        }
                        if picture == nil {
                            MarqueeText(text: text, font: .system(size: unit * (preview ? 20.7 : 16)),
                                        fontWeight: .bold, color: .black, alignment: .center,
                                        spacing: 40 * unit, speed: 38 * unit)
                                .frame(width: 378 * unit, height: 32 * unit)
                                .id(proxy.size.width)
                        }
                    }.frame(width: proxy.size.width, height: proxy.size.height)
                }
            }
            .task(id: item?.key) {
                picture = nil
                let prefix = "data:image/png;base64,"
                guard let source = item?.image, source.hasPrefix(prefix),
                      let bytes = Data(base64Encoded: String(source.dropFirst(prefix.count))),
                      let image = UIImage(data: bytes)?.cgImage else { return }
                // The lower half contains two masks, not visible title artwork.
                picture = image.cropping(to: CGRect(x: 0, y: 0, width: image.width, height: min(72, image.height)))
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(text)
    }
}
