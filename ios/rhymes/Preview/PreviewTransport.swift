import SwiftUI

struct PreviewTransport: View {
    let controller: PreviewPlayback
    let soundEnabled: Bool
    let enabled: Bool
    let onTogglePlay: () -> Void
    let onToggleSound: () -> Void
    let onPreviousMeasure: () -> Void
    let onNextMeasure: () -> Void
    let fullscreen: () -> Void

    var body: some View {
        HStack(spacing: 0) {
            control(soundEnabled ? "chart.preview.soundOff" : "chart.preview.soundOn",
                    soundEnabled ? "speaker.wave.2.fill" : "speaker.slash.fill", onToggleSound)
            Spacer(minLength: 0)
            Group {
                control("chart.preview.previousMeasure", "chevron.left", onPreviousMeasure)
                control(controller.isPlaying ? "chart.preview.pause" : "chart.preview.play",
                        controller.isPlaying ? "pause.fill" : "play.fill", onTogglePlay)
                    .font(.title2)
                control("chart.preview.nextMeasure", "chevron.right", onNextMeasure)
            }
            .disabled(!enabled)
            Spacer(minLength: 0)
            control("chart.preview.fullscreen", "arrow.up.left.and.arrow.down.right", fullscreen)
        }
        .buttonStyle(.borderless)
        .labelStyle(.iconOnly)
    }

    private func control(_ label: LocalizedStringKey, _ icon: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Label(label, systemImage: icon).frame(width: 44, height: 44).contentShape(.rect)
        }
    }
}
