import CoreMotion
import Shared
import SwiftUI

struct PrintedCard: View {
    let item: Collectible
    let card: OngekiCard
    let printed: Bool
    let foil: Bool
    let settings: CardAppearance
    let patches: [CardPatch]
    let toast: DetailToast
    @Environment(\.scenePhase) private var phase
    @Environment(\.accessibilityReduceMotion) private var reducedMotion
    @GestureState private var drag: CGPoint?
    @State private var motion = CGPoint.zero

    private var skill: OngekiSkill { settings.skill(card: card) }

    private var skillStyle: (icon: String?, ink: Color) {
        switch skill.category {
        case "Boost": ("og_boost", Color(hex: "D52A42"))
        case "DangerBoost": ("og_boost_danger", Color(hex: "D52A42"))
        case "Guard": ("og_guard", Color(hex: "008B54"))
        case "DangerGuard": ("og_guard_danger", Color(hex: "008B54"))
        case "Support": ("og_assist", Color(hex: "098DC7"))
        case "Attack": ("og_attack", Color(hex: "D6680A"))
        case "DangerAttack": ("og_attack_danger", Color(hex: "D6680A"))
        default: (nil, .gray)
        }
    }

    // Standard gloss uses the original cutouts.
    private var finishMask: String {
        switch item.rare {
        case "N", "R": "og_mask_compact"
        case "SR": "og_mask_sr"
        default: "og_mask_wide"
        }
    }

    var body: some View {
        let tilt = printed ? (drag ?? motion) : .zero
        let angled = printed && !reducedMotion
        let active = angled && phase == .active && drag == nil
        let pitch = 3 * (1 - abs(tilt.y)) - 25 * tilt.y
        let yaw = -5 * (1 - abs(tilt.x)) + 30 * tilt.x
        Color.clear.aspectRatio(720.0 / 1010.0, contentMode: .fit)
            .overlay {
                GeometryReader { proxy in
                    let u = proxy.size.width / 100
                    face(tilt: tilt)
                        .shadow(color: .black.opacity(0.32), radius: 6,
                                x: -tilt.x * u * 4, y: u * (2.5 - tilt.y * 3))
                }
            }
            .rotationEffect(.degrees(angled ? -2 : 0))
            .rotation3DEffect(.degrees(angled ? pitch : 0), axis: (1, 0, 0), perspective: 0.25)
            .rotation3DEffect(.degrees(angled ? yaw : 0), axis: (0, 1, 0), perspective: 0.25)
            .animation(reducedMotion ? nil : .spring(duration: 0.28, bounce: 0.1), value: drag == nil)
            .padding(.horizontal, 20)
            .padding(.vertical, 26)
            .modifier(ArtworkActions(path: item.imageUrl, toast: toast, render: printed || !settings.original ? { image in
                // Supply a decoded image synchronously. ImageRenderer cannot wait for the artwork task.
                let renderer = ImageRenderer(content: face(tilt: tilt, artwork: image).frame(width: 360, height: 505))
                renderer.scale = 2
                return renderer.uiImage
            } : nil))
            .task(id: active) {
                if active { await trackTilt() } else { motion = .zero }
            }
    }

    private func face(tilt: CGPoint, artwork: UIImage? = nil) -> some View {
        GeometryReader { proxy in
            let u = proxy.size.width / 100
            let shape = RoundedRectangle(cornerRadius: u * 5, style: .circular)
            ZStack {
                // Remove only the transparent margins of the 768 × 1052 texture.
                Color.clear.overlay {
                    Group {
                        if let artwork {
                            Image(uiImage: artwork).resizable()
                        } else {
                            CollectibleArtwork(item: item)
                        }
                    }
                        .frame(width: proxy.size.width * 768 / 720,
                               height: proxy.size.height * 1052 / 1010)
                }
                if settings.needsPatches && !patches.isEmpty {
                    let px = proxy.size.width / 720
                    ZStack(alignment: .topLeading) {
                        Color.clear
                        ForEach(patches) { patch in
                            if settings.usesPatch(index: patch.id) {
                                Image(uiImage: patch.image).resizable()
                                    .frame(width: patch.image.size.width * px, height: patch.image.size.height * px)
                                    .offset(x: patch.x * px, y: patch.y * px)
                            }
                        }
                        if settings.shows(label: .attribute) && !settings.shows(label: .rarity) {
                            Image("og_" + card.attribute.lowercased(), bundle: .main).renderingMode(.original)
                                .resizable().frame(width: px * 120, height: px * 120).clipShape(Circle())
                                .offset(x: 3 * px, y: 6 * px)
                        }
                    }.allowsHitTesting(false)
                }
                if printed {
                    CardFoil(tilt: tilt, foil: foil)
                        .mask {
                            if foil && settings.hasHeader {
                                // Keep the first 140 of 1010 rows clear for the attribute,
                                // rarity and optional grade, then fade in the entire finish.
                                LinearGradient(stops: [
                                    .init(color: .clear, location: 0),
                                    .init(color: .clear, location: 0.145),
                                    .init(color: .white.opacity(0.5), location: 0.18),
                                    .init(color: .white, location: 0.215),
                                    .init(color: .white, location: 0.52),
                                    .init(color: .white.opacity(0.38), location: 0.64),
                                    .init(color: .white.opacity(0.38), location: 0.78),
                                    .init(color: .white, location: 0.94)
                                ], startPoint: .top, endPoint: .bottom)
                            } else if settings.needsPatches {
                                Color.white
                            } else {
                                Image(finishMask, bundle: .main).renderingMode(.original).resizable()
                            }
                        }
                        .allowsHitTesting(false)
                }
                if settings.bloom != 0 {
                    let enhanced = settings.bloom == 2
                    let px = proxy.size.width / 720
                    Image(enhanced ? "og_bloom" : "og_kaika", bundle: .main).renderingMode(.original)
                        .resizable().scaledToFit().frame(width: enhanced ? px * 174 : u * 15)
                        .offset(x: enhanced ? 0 : u * 1.6, y: enhanced ? px * 138 : u * 19)
                        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
                        .allowsHitTesting(false)
                }
                labels(u).padding(.horizontal, u * 4).padding(.bottom, u * 16)
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottom)
                    .contentShape(Rectangle())
                    .gesture(DragGesture(minimumDistance: 6).updating($drag) { value, state, _ in
                        state = CGPoint(x: min(1, max(-1, 2 * value.location.x / proxy.size.width - 1)),
                                        y: min(1, max(-1, 2 * value.location.y / proxy.size.height - 1)))
                    }, isEnabled: printed)
            }
            .frame(width: proxy.size.width, height: proxy.size.height)
            .clipShape(shape)
            .overlay { shape.strokeBorder(.white.opacity(0.72), lineWidth: 1) }
            .compositingGroup()
        }
    }

    private func labels(_ u: CGFloat) -> some View {
        VStack(spacing: 0) {
            HStack(alignment: .bottom, spacing: u) {
                if settings.shows(label: .power) {
                    VStack(spacing: -u * 0.4) {
                        Text(verbatim: "MAX攻撃力").font(.system(size: u * 2.65, weight: .bold))
                        Text(verbatim: settings.power(card: card)).font(.system(size: u * 8, weight: .black))
                    }
                    .italic().foregroundStyle(Color(hex: "9A273D"))
                    .shadow(color: .white, radius: 0, x: u * 0.33)
                    .shadow(color: .white, radius: 0, x: -u * 0.33)
                    .shadow(color: .white, radius: 0, y: u * 0.33)
                    .shadow(color: .white, radius: 0, y: -u * 0.33)
                    .shadow(color: .black.opacity(0.56), radius: 1, x: 0.5, y: 1)
                }
                if settings.shows(label: .stars) {
                    HStack(spacing: 0) {
                        let starSize = u * min(5, 32 / CGFloat(max(1, card.maxStars)))
                        ForEach(0..<Int(card.maxStars), id: \.self) { _ in
                            Image("og_star", bundle: .main).renderingMode(.original).resizable().scaledToFit().frame(width: starSize)
                        }
                    }.padding(.bottom, u)
                }
                Spacer()
            }
            if settings.shows(label: .skill) {
                HStack(spacing: 0) {
                    if let icon = skillStyle.icon {
                        Image(icon, bundle: .main).renderingMode(.original).resizable().scaledToFit().frame(width: u * 12, height: u * 12).background(Color(hex: "FFF7E7"))
                    }
                    VStack(spacing: 0) {
                        Text(skill.name).font(.system(size: u * 2.9, weight: .bold))
                            .padding(.horizontal, u).frame(maxWidth: .infinity, alignment: .leading).background(skillStyle.ink)
                        Text(skill.info).font(.system(size: u * 2.35)).foregroundStyle(Color(hex: "182332"))
                            .lineLimit(2...4).padding(u).frame(maxWidth: .infinity, alignment: .leading)
                    }
                }
                .background(LinearGradient(colors: [Color(hex: "FFF6DC").opacity(0.91), Color(hex: "DAE9EF").opacity(0.72), Color(hex: "FFFAED").opacity(0.79)],
                                           startPoint: .topLeading, endPoint: .bottomTrailing))
                .overlay { Rectangle().strokeBorder(.white.opacity(0.76), lineWidth: 0.5) }
            }
        }.foregroundStyle(.white)
    }

    @MainActor private func trackTilt() async {
        let manager = CMMotionManager()
        if manager.isDeviceMotionAvailable {
            manager.deviceMotionUpdateInterval = 1.0 / 30
            manager.startDeviceMotionUpdates()
        } else if manager.isAccelerometerAvailable {
            manager.accelerometerUpdateInterval = 1.0 / 30
            manager.startAccelerometerUpdates()
        } else { return }
        defer {
            manager.stopDeviceMotionUpdates()
            manager.stopAccelerometerUpdates()
        }
        let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
            .first { $0.activationState == .foregroundActive }
        let tracker = CardTiltTracker()
        var orientation: UIInterfaceOrientation?
        while !Task.isCancelled {
            if let g = manager.deviceMotion?.gravity ?? manager.accelerometerData?.acceleration {
                let display = scene?.effectiveGeometry.interfaceOrientation
                let xy: (Double, Double) = switch display {
                case .landscapeLeft: (-g.y, g.x)
                case .landscapeRight: (g.y, -g.x)
                case .portraitUpsideDown: (-g.x, -g.y)
                default: (g.x, g.y)
                }
                if orientation != display {
                    tracker.reset()
                    orientation = display
                }
                tracker.update(horizontal: Float(xy.0), pitch: Float(atan2(-xy.1, -g.z)),
                               seconds: ProcessInfo.processInfo.systemUptime)
                let next = CGPoint(x: CGFloat(tracker.x), y: CGFloat(tracker.y))
                if motion != next {
                    withAnimation(.spring(duration: next == .zero ? 0.36 : 0.17, bounce: 0.06)) {
                        motion = next
                    }
                }
            }
            do { try await Task.sleep(for: .milliseconds(33)) } catch { return }
        }
    }
}

private struct CardFoil: View, Animatable {
    var tilt: CGPoint
    let foil: Bool
    var animatableData: AnimatablePair<CGFloat, CGFloat> {
        get { .init(tilt.x, tilt.y) }
        set { tilt = CGPoint(x: newValue.first, y: newValue.second) }
    }

    var body: some View {
        // Shift the diffraction bands across fixed flakes, keeping the artwork still.
        let x = 0.38 + 0.54 * tilt.x
        let y = 0.35 + 0.48 * tilt.y
        let slope = 0.24 + 0.12 * tilt.y - 0.06 * tilt.x
        let start = UnitPoint(x: x - 0.52, y: y - slope)
        let end = UnitPoint(x: x + 0.52, y: y + slope)
        ZStack {
            if foil {
                Image("og_fleck", bundle: .main).renderingMode(.original).resizable().opacity(0.65)
                Image("og_emboss", bundle: .main).renderingMode(.original).resizable()
                Image("og_prism", bundle: .main).renderingMode(.original).resizable()
                    .hueRotation(.degrees(135 * tilt.x - 105 * tilt.y))
                    .mask {
                        LinearGradient(colors: [0.28, 0.95, 0.42, 0.65, 1, 0.55, 0.32, 0.92, 0.28].map { Color.white.opacity($0) },
                                       startPoint: start, endPoint: end)
                    }
                LinearGradient(colors: [.clear, .purple.opacity(0.07), .cyan.opacity(0.11),
                                        .yellow.opacity(0.07), .clear, .pink.opacity(0.09),
                                        .cyan.opacity(0.12), .purple.opacity(0.06), .clear],
                               startPoint: start, endPoint: end)
                    .blendMode(.screen)
            }
            let reach: CGFloat = foil ? 0.14 : 0.13
            let rise = foil ? slope * reach / 0.52 : 0.055 + 0.045 * tilt.y
            let cx = foil ? x : 0.30 + 0.8 * tilt.x
            let cy = foil ? y : 0.24 + 0.72 * tilt.y
            LinearGradient(colors: [.clear, .cyan.opacity(0.04), .white.opacity(foil ? 0.22 : 0.10), .pink.opacity(0.04), .clear],
                           startPoint: UnitPoint(x: cx - reach, y: cy - rise),
                           endPoint: UnitPoint(x: cx + reach, y: cy + rise))
                .opacity(foil ? 0.68 + 0.32 * min(1, hypot(tilt.x, tilt.y)) : min(1, 2 * hypot(tilt.x, tilt.y)))
        }
    }
}
