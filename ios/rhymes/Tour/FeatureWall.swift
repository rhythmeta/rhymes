import SwiftUI

struct FeatureWall: View {
    let active: Bool
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.scenePhase) private var scene
    @GestureState private var touching = false
    @State private var elapsed: TimeInterval = 0
    @State private var started: Date?

    private static let cards = (HomeTool.tools(mai: true).filter { $0 != .random && $0 != .scores } + [.overPower])
        .map(\.card)

    private var running: Bool { active && !reduceMotion && scene == .active && !touching }

    var body: some View {
        VStack(spacing: 0) {
            Text("更多功能").font(.largeTitle.bold()).padding(.vertical, 12)
            GeometryReader { proxy in
                let height: CGFloat = FeatureCard.height * 4 + 12 * 3
                let scale = min(1, max(0.68, proxy.size.height / height))
                let width = proxy.size.width / scale
                ScrollView {
                    TimelineView(.animation(minimumInterval: 1.0 / 60, paused: !running)) { clock in
                        let time = elapsed + (started.map { clock.date.timeIntervalSince($0) } ?? 0)
                        VStack(spacing: 12) {
                            ForEach(0..<4, id: \.self) { row in
                                strip(row, time: time, width: width)
                            }
                        }
                        .frame(width: width, height: height)
                        .scaleEffect(scale)
                        .frame(width: proxy.size.width, height: height * scale)
                    }
                    .frame(minHeight: proxy.size.height)
                }
                .scrollBounceBehavior(.basedOnSize).scrollIndicators(.hidden)
                .simultaneousGesture(DragGesture(minimumDistance: 0).updating($touching) { _, state, _ in state = true })
            }.frame(maxWidth: 800).clipped()
        }
        .onChange(of: running, initial: true) {
            if running {
                started = .now
            } else if let start = started {
                elapsed += Date.now.timeIntervalSince(start)
                started = nil
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("更多功能")
        .accessibilityValue(Self.cards.map { $0.title + "，" + $0.subtitle }.joined(separator: "。"))
    }

    private func strip(_ row: Int, time: Double, width: CGFloat) -> some View {
        let direction = row.isMultiple(of: 2) ? -1.0 : 1.0
        let offset = reduceMotion ? 0.5 - Double(row * 2 + 1)
            : Double(row) * 2.35 + direction * time * (0.15 + Double(row) * 0.014)
        let period = Double(Self.cards.count)
        return ZStack {
            ForEach(Self.cards.indices, id: \.self) { index in
                let position = Double(index) + offset
                let centered = position - floor(position / period + 0.5) * period
                let distance = centered * 188
                let phase = max(-1, min(1, distance / max(1, width / 2)))
                let depth = phase * phase
                let x = distance * (1 - 0.14 * depth)
                if abs(x) < width / 2 + 110 {
                    Self.cards[index]
                        .frame(width: 176)
                        .rotation3DEffect(.degrees(34 * phase), axis: (0, 1, 0), perspective: 0.25)
                        .scaleEffect(1 - 0.22 * depth)
                        .opacity((1 - 0.5 * depth) * min(1, period / 2 - abs(centered)))
                        .offset(x: x)
                }
            }
        }.frame(width: width, height: FeatureCard.height)
    }
}
