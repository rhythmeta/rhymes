import AVFoundation
import SwiftUI
import Vision
import VisionKit

struct CabinetScanPage: View {
    @Environment(AppStore.self) private var store
    @Environment(\.scenePhase) private var phase
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var ready = false
    @State private var unavailable = false
    @State private var code: String?
    @State private var destination: String?
    @State private var visible = false
    @State private var absent = false
    @State private var suppressed: String?

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            if unavailable {
                Button { destination = "" } label: {
                    Label(cabinetText("input.header"), systemImage: "qrcode")
                        .labelStyle(.iconOnly).font(.largeTitle)
                        .foregroundStyle(.white).padding()
                }
                .accessibilityHint(Text(cabinetText("camera")))
            } else if ready && visible && phase == .active && destination == nil {
                CabinetScanner { value in
                    guard let value else { unavailable = true; return }
                    absent = value.isEmpty
                    if !absent && value != suppressed { code = value }
                }
                .ignoresSafeArea()
            }
        }
        .overlay(alignment: .bottom) {
            VStack(spacing: 0) {
                if let code, ready, visible, !unavailable, phase == .active, destination == nil {
                    Button { destination = code } label: {
                        SgwcmaidScanCard(code: code)
                    }
                    .buttonStyle(.plain)
                    .padding(.bottom, 12)
                    .transition(reduceMotion ? .opacity : .move(edge: .bottom).combined(with: .opacity))
                }
            }
            .animation(reduceMotion ? .easeOut(duration: 0.15) : .spring(duration: 0.3, bounce: 0.16), value: code)
        }
        .toolbar(.hidden, for: .navigationBar)
        .toolbarBackground(.hidden, for: .tabBar)
        .onAppear { visible = true }
        .onDisappear { visible = false; code = nil; suppressed = nil; absent = false }
        .task(id: phase) {
            guard phase == .active else { return }
            let allowed = DataScannerViewController.isSupported && AVCaptureDevice.authorizationStatus(for: .video) != .denied
            if allowed {
                let granted = await AVCaptureDevice.requestAccess(for: .video)
                guard !Task.isCancelled else { return }
                ready = granted && DataScannerViewController.isAvailable
            } else { ready = false }
            unavailable = !ready
        }
        .task(id: absent) {
            guard absent else { return }
            try? await Task.sleep(for: .milliseconds(1500))
            if !Task.isCancelled { code = nil; suppressed = nil }
        }
        .task(id: code) {
            guard let code else { return }
            try? await Task.sleep(for: .seconds(4))
            if !Task.isCancelled { suppressed = code; self.code = nil }
        }
        .navigationDestination(item: $destination) { token in
            ScoreImportPage(session: store.sgwcmaidImport, initialCode: token)
        }
    }
}

private struct SgwcmaidScanCard: View {
    let code: String

    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: "qrcode")
                .font(.title3)
                .foregroundStyle(.tint)
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text(cabinetText("card"))
                    .font(.subheadline.bold())
                Text(code)
                    .font(.caption.monospaced())
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }
            Spacer(minLength: 8)
            Image(systemName: "chevron.right")
                .font(.caption.bold())
                .foregroundStyle(.tertiary)
                .accessibilityHidden(true)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 10)
        .background(.ultraThinMaterial, in: .rect(cornerRadius: 16))
        .overlay {
            RoundedRectangle(cornerRadius: 16)
                .strokeBorder(.tint.opacity(0.35))
        }
        .contentShape(.rect(cornerRadius: 16))
        .padding(.horizontal, 20)
        .accessibilityElement(children: .combine)
        .accessibilityLabel(Text(cabinetText("card")))
        .accessibilityValue(Text(code))
    }
}

private struct CabinetScanner: UIViewControllerRepresentable {
    let finish: (String?) -> Void

    func makeCoordinator() -> Coordinator { Coordinator(finish) }
    func makeUIViewController(context: Context) -> DataScannerViewController {
        let scanner = DataScannerViewController(
            recognizedDataTypes: [.barcode(symbologies: [.qr])],
            isGuidanceEnabled: false,
            isHighlightingEnabled: false
        )
        scanner.delegate = context.coordinator
        let coordinator = context.coordinator
        Task {
            do { try scanner.startScanning() }
            catch { coordinator.complete(nil) }
        }
        return scanner
    }
    func updateUIViewController(_ scanner: DataScannerViewController, context: Context) {}
    static func dismantleUIViewController(_ scanner: DataScannerViewController, coordinator: Coordinator) {
        scanner.stopScanning()
        coordinator.finish = nil
    }

    final class Coordinator: NSObject, DataScannerViewControllerDelegate {
        var finish: ((String?) -> Void)?
        init(_ finish: @escaping (String?) -> Void) {
            self.finish = finish
        }
        func dataScanner(_ scanner: DataScannerViewController, didRemove items: [RecognizedItem], allItems: [RecognizedItem]) {
            if allItems.isEmpty { finish?("") }
        }
        func complete(_ value: String?) {
            finish?(value)
            finish = nil
        }
        func dataScanner(_ scanner: DataScannerViewController, didAdd items: [RecognizedItem], allItems: [RecognizedItem]) {
            for case .barcode(let barcode) in items {
                if let value = barcode.payloadStringValue, let token = SgwcmaidCode.extract(value) {
                    finish?(token)
                }
            }
        }
    }
}
