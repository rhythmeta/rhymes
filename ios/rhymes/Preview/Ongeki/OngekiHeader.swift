import Shared
import SwiftUI

/// The plate atlas uses a 1080-wide coordinate system independent of the 608-wide field.
struct OngekiHeader: View {
    let scene: OngekiScene
    let player: String
    let title: String
    let rating: Double
    let artwork: ChuniPlayerArt
    let speed: Float
    let mirror: Bool
    let controller: PreviewPlayback
    let active: Bool

    var body: some View {
        let animated = active && rating >= 20 && controller.isPlaying
        let pausedTime = active && rating >= 20 && !animated ? controller.positionMs : 0
        TimelineView(.animation(paused: !animated)) { _ in
            let position = animated ? controller.currentPositionMs() : pausedTime
            Canvas { context, size in
                let height = 1080 / scene.aspectRatio
                context.scaleBy(x: size.width / 1080, y: size.height / height)
                draw(in: context, height: height, position: position)
            }
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }

    private func draw(in context: GraphicsContext, height: CGFloat, position: Double) {
        let art = scene.art.hud
        func sprite(_ image: CGImage?, _ x: CGFloat, _ y: CGFloat, _ w: CGFloat, _ h: CGFloat) {
            guard let image else { return }
            context.draw(Image(decorative: image, scale: 1), in: CGRect(x: x - w/2, y: y - h/2, width: w, height: h))
        }
        func label(_ value: String, _ x: CGFloat, _ y: CGFloat, _ width: CGFloat, _ size: CGFloat,
                   _ color: Color = .black, centered: Bool = true) {
            var c = context
            let text = c.resolve(Text(verbatim: value).font(.system(size: size)).foregroundStyle(color))
            let w = text.measure(in: .init(width: 10000, height: 100)).width
            c.translateBy(x: x, y: y)
            c.scaleBy(x: min(1, width / max(1, w)), y: 1)
            c.draw(text, at: .zero, anchor: centered ? .center : .leading)
        }
        func digit(_ atlas: CGImage?, _ index: Int, _ x: CGFloat, _ y: CGFloat, _ scale: CGFloat,
                   in canvas: GraphicsContext, black: Bool = true) {
            guard let atlas else { return }
            let w = CGFloat(atlas.width) / 4 * scale
            let h = CGFloat(atlas.height) / 4 * scale
            let left = x - w / 2
            let top = y - h / 2
            var c = canvas
            c.clip(to: Path(CGRect(x: left, y: top, width: w, height: h)))
            if black { c.addFilter(.colorMultiply(.black)) }
            c.draw(Image(decorative: atlas, scale: 1), in: CGRect(
                x: left - CGFloat(index % 4) * w, y: top - CGFloat(index / 4) * h, width: 4*w, height: 4*h))
        }
        if let plate = artwork.plate {
            let split = plate.height * 168 / 296
            sprite(plate.cropping(to: CGRect(x: 0, y: 0, width: plate.width, height: split)), 540, 84, 1080, 168)
            sprite(plate.cropping(to: CGRect(x: 0, y: split, width: plate.width, height: plate.height - split)),
                   540, height - 64, 1080, 128)
        } else {
            let fill = Color(red: 249/255, green: 244/255, blue: 223/255)
            context.fill(Path(CGRect(x: 0, y: 0, width: 1080, height: 154)), with: .color(fill))
            context.fill(Path(CGRect(x: 0, y: height - 60, width: 1080, height: 60)), with: .color(fill))
        }
        sprite(art["hud_frame"], 164.2, 82.6, 122.4, 122.4)
        if let icon = artwork.character ?? art["hud_avatar"] {
            let side = min(icon.width, icon.height)
            sprite(icon.cropping(to: CGRect(x: (icon.width-side)/2, y: (icon.height-side)/2, width: side, height: side)),
                   164.2, 82.6, 108.288, 108.288)
        }
        let rarity = artwork.trophy?.rare?.lowercased() ?? "normal"
        sprite(art["hud_title_" + rarity] ?? art["hud_title_normal"], 377.2, 46.7, 327.128, 49.44)
        label(title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "ONGEKI" : title, 376.4, 46.7, 311, 13.2)
        sprite(art["hud_level"], 259.2, 90.4, 89.6, 48.72)
        sprite(art["hud_name"], 416.2, 88.53, 240.35, 41.8)
        label(player, 416.2, 90.4, 234, 28.6)
        sprite(art["hud_ribbon"], 55.3, 165, 130, 333)
        sprite(art["hud_soka"], 55.3, 106, 85, 50)
        for (i, ch) in String(scene.battlePoint).enumerated() {
            digit(art["hud_bp"], ch.wholeNumberValue ?? 0, 31.5 + CGFloat(i)*10.5 + (i >= 2 ? 6 : 0),
                  149.5, 0.7, in: context)
        }
        digit(art["hud_bp"], 13, 50.25, 149.5, 0.7, in: context)
        sprite(art["hud_" + scene.difficulty] ?? art["hud_lunatic"], 925.1, 81, 310, 162)
        sprite(scene.art.jacket, 841.6, 95.2, 99.33, 99.33)
        let plus = scene.level.hasSuffix("+")
        let digits = plus ? String(scene.level.dropLast()) : scene.level
        if (1...2).contains(digits.count), digits.allSatisfy(\.isNumber) {
            let x: CGFloat = 919.9 - CGFloat(digits.count - 1)*7 - (plus ? 4 : 0)
            for (i, ch) in digits.enumerated() {
                digit(art["hud_music_level"], ch.wholeNumberValue ?? 0, x + 14*CGFloat(i), 71.7, 0.5, in: context)
            }
            if plus { sprite(art["hud_plus"], 933.9, 63.5, 20, 20) }
        } else {
            label(scene.level.isEmpty ? "–" : scene.level, 919.9, 71.7, 46, 21)
        }
        label(speed == 20 ? "SONIC" : String(format: "%.2f", speed), 947.7, 137.1, 40, 12,
              Color(white: 240/255), centered: false)
        sprite(art[mirror ? "hud_mirror_on" : "hud_mirror_off"], 1044.6, 137.1, 25, 12)

        let value = Int((rating * 1000).rounded()).clamped(to: 0...99999)
        let band = [0,4,7,9,11,13,15,17,18,19,21,22].lastIndex { value >= $0 * 1000 } ?? 0
        let atlas = art["hud_rating_\(band)"]
        sprite(art["hud_rating_label_\(band)"], 258.6, 129.1, 80, 22)

        context.drawLayer { c in
            if value >= 10000 { digit(atlas, value / 10000, 324.6, 125.4, 1, in: c, black: false) }
            digit(atlas, value / 1000 % 10, value >= 10000 ? 349.6 : 324.6, 125.4, 1, in: c, black: false)
            let dot: CGFloat = value >= 10000 ? 366.6 : 341.6
            digit(atlas, 12, dot, 129.05, 0.8, in: c, black: false)
            digit(atlas, value / 100 % 10, dot + 13, 129.05, 0.8, in: c, black: false)
            digit(atlas, value / 10 % 10, dot + 30.54, 129.05, 0.8, in: c, black: false)
            digit(atlas, value % 10, dot + 48.08, 129.05, 0.8, in: c, black: false)
            let phase = position.truncatingRemainder(dividingBy: 3000) / 2000
            if value >= 20000, phase <= 1, let shine = art["hud_shine"] {
                c.blendMode = .sourceAtop
                c.opacity = 150/255
                c.draw(Image(decorative: shine, scale: 1),
                       in: CGRect(x: 187 + phase*205, y: 50, width: 152, height: 152))
            }
        }
    }
}
