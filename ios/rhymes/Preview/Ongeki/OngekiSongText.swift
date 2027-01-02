import SwiftUI

/// Song and artist scroll on the UI clock even while the playfield is paused.
struct OngekiSongText: View {
    let song: String
    let artist: String
    let ratio: CGFloat
    let active: Bool
    @State private var start = Date.now

    private var scrolls: Bool {
        func width(_ text: String, size: CGFloat) -> CGFloat {
            (text as NSString).size(withAttributes: [.font: UIFont.systemFont(ofSize: size)]).width
        }
        return width(song, size: 18) > 180 || width(artist, size: 11) > 180
    }

    var body: some View {
        TimelineView(.animation(paused: !active || !scrolls)) { clock in
            Canvas { context, size in
                context.scaleBy(x: size.width / 1080, y: size.height * ratio / 1080)
                draw(in: context, elapsed: clock.date.timeIntervalSince(start))
            }
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }

    private func draw(in context: GraphicsContext, elapsed: Double) {
        func marquee(_ value: String, y: CGFloat, size: CGFloat, color: Color) {
            var c = context
            c.clip(to: Path(CGRect(x: 899.4, y: 85, width: 180, height: 40)))
            let text = c.resolve(Text(verbatim: value).font(.system(size: size)).foregroundStyle(color))
            let w = text.measure(in: .init(width: 10000, height: 100)).width
            let period = w + 3 * size
            let offset = w > 180 ? (max(0, elapsed - 1)*30).truncatingRemainder(dividingBy: period) : 0
            c.draw(text, at: CGPoint(x: 899.4 - offset, y: y), anchor: .leading)
            if w > 180 && period - offset < 180 {
                c.draw(text, at: CGPoint(x: 899.4 + period - offset, y: y), anchor: .leading)
            }
        }
        marquee(song, y: 98.2, size: 18, color: .white)
        marquee(artist, y: 116.9, size: 11, color: Color(white: 150/255))
    }
}
