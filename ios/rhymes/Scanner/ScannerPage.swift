import AVFoundation
import PhotosUI
import Shared
import SwiftUI

struct ScannerPage: View {
    let player: Profile
    @Environment(AppStore.self) private var store
    @Environment(SongNavigation.self) private var navigation
    @Environment(\.scenePhase) private var phase
    @Environment(\.openURL) private var openURL
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @AppStorage("scanner.showBoundingBoxes") private var showBoxes = false
    @State private var orientation = ScannerDeviceOrientation()
    @State private var recognizer = ScanRecognizer()
    @State private var visible = false
    @State private var permission = AVCaptureDevice.authorizationStatus(for: .video)
    @State private var cameraFailed = false
    @State private var destination: String?
    @State private var entry: ScanReviewItem?
    @State private var code: String?
    @State private var suppressed: String?
    @State private var lastSeen = Date.distantPast
    @State private var output = ScanOutput()
    @State private var capture: ScannerCameraCapture

    init(player: Profile) {
        self.player = player
        _capture = State(initialValue: ScannerCameraCapture(maimai: player.game == .maimai))
    }
    @State private var picking = false
    @State private var photo: PhotosPickerItem?
    @State private var processing = false
    @State private var failed = false
    @State private var saving = false
    @State private var feedback: String?
    @State private var generation = UUID()

    private var models: ScanModelState { store.scanModels.state(player.game) }
    private var catalog: InstalledCatalog? {
        guard let catalog = store.state(player.game).catalog, catalog.songs[player.server]?.isEmpty == false else { return nil }
        return catalog
    }
    private var active: Bool {
        visible && phase == .active && destination == nil && entry == nil && !navigation.presenting && !picking
    }
    private var live: Bool { active && photo == nil && permission == .authorized && !cameraFailed }
    private var source: ScanSource {
        ScanSource(player: player, catalog: catalog, aliases: player.game == .maimai ? store.cloud.aliases(player.game).index : nil,
                   installation: models.installed, orientation: orientation.orientation, photo: photo != nil)
    }

    private var sideways: Bool {
        player.game == .chunithm && photo == nil && orientation.orientation != .portrait &&
            output.reading != nil && code == nil && !failed
    }

    private var resultID: String? {
        guard code == nil, !processing, !failed, let reading = output.reading else { return nil }
        return [reading.song.id, reading.chart?.type, reading.chart?.difficulty,
                reading.isScore ? "score" : "song"].compactMap { $0 }.joined(separator: ":")
    }

    private var resultTransition: AnyTransition {
        reduceMotion ? .opacity : .asymmetric(
            insertion: .move(edge: .bottom).combined(with: .opacity).combined(with: .scale(scale: 0.9)),
            removal: .opacity.combined(with: .scale(scale: 0.95)))
    }

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            camera.ignoresSafeArea()
            VStack {
                HStack {
                    Spacer()
                    if photo != nil {
                        Button("返回实时扫描", systemImage: "xmark", action: reset)
                    }
                    Button("选择照片", systemImage: "photo.on.rectangle") { picking = true }
                }
                .labelStyle(.iconOnly).buttonStyle(.glass).buttonBorderShape(.circle)
                .controlSize(.large).tint(.white)
                Spacer()
                if let feedback { Text(feedback).padding(10).background(.regularMaterial, in: .capsule) }
                if !sideways { panel }
            }
            .padding(.horizontal, 18).padding(.vertical, 12)
            if sideways {
                GeometryReader { proxy in
                    VStack(spacing: 12) {
                        Spacer()
                        panel
                    }
                    .frame(width: min(440, max(1, proxy.size.height - 128)), height: proxy.size.width)
                    .padding(.bottom, 32)
                    .rotationEffect(.degrees(90 * Double(orientation.orientation.rawValue)))
                    .position(x: proxy.size.width / 2, y: proxy.size.height / 2)
                }
                .transition(resultTransition)
            }
        }
        .animation(reduceMotion ? nil : .snappy, value: resultID)
        .toolbar(.hidden, for: .navigationBar)
        .toolbarBackground(.hidden, for: .tabBar)
        .photosPicker(isPresented: $picking, selection: $photo, matching: .images)
        .navigationDestination(item: $destination) { token in
            ScoreImportPage(session: store.sgwcmaidImport, initialCode: token)
        }
        .sheet(item: $entry, onDismiss: reset) { item in
            ScoreEntryView(sheet: item.sheet, best: item.sheet.best(store), initial: item.draft)
        }
        .onAppear {
            ScannerOrientationPolicy.setScanning(true)
            visible = true
        }
        .onDisappear {
            ScannerOrientationPolicy.setScanning(false)
            visible = false
            reset()
        }
        .task { await models.restore() }
        .task(id: active) {
            guard active else { return }
            permission = AVCaptureDevice.authorizationStatus(for: .video)
            if permission == .notDetermined {
                _ = await AVCaptureDevice.requestAccess(for: .video)
                permission = AVCaptureDevice.authorizationStatus(for: .video)
            }
        }
        .task(id: live) { if live && player.game == .chunithm { await orientation.track() } }
        .onChange(of: live) { if !live { generation = UUID() } }
        .onChange(of: orientation.orientation) { if photo == nil { clearReading() } }
        .onChange(of: models.installed) {
            if photo == nil { clearReading() }
            else if let photo, code == nil, !processing { Task { await readPhoto(photo) } }
        }
        .task(id: photo) { if let photo { await readPhoto(photo) } }
        .task(id: active && output.reading != nil ? photo : nil) {
            guard active, photo != nil, output.reading != nil else { return }
            do { try await Task.sleep(for: .seconds(5)) } catch { return }
            reset()
        }
        .task(id: code) {
            guard let code, photo == nil else { return }
            try? await Task.sleep(for: .seconds(4))
            if !Task.isCancelled { suppressed = code; self.code = nil }
        }
        .task(id: feedback) {
            guard feedback != nil else { return }
            try? await Task.sleep(for: .seconds(2))
            if !Task.isCancelled { feedback = nil }
        }
    }

    @ViewBuilder private var camera: some View {
        ZStack {
            if permission == .authorized && !cameraFailed {
                ScannerCameraPreview(capture: capture, enabled: active, analyzing: live && !failed,
                    landscape: orientation.orientation.rawValue, qrOnly: models.installed == nil || catalog == nil,
                    onFrame: readFrame, onError: { cameraFailed = true })
            }
            if showBoxes && live && code == nil {
                ScannerDetectionOverlay(boxes: output.boxes, imageSize: output.size, orientation: orientation.orientation)
            }
        }
    }

    @ViewBuilder private var panel: some View {
        if let code {
            Button { destination = code } label: { SgwcmaidScanCard(code: code) }.buttonStyle(.plain)
        } else if processing {
            ProgressView(L10n.text("正在识别照片…")).padding().background(.regularMaterial, in: .capsule)
        } else if failed && catalog != nil && models.installed != nil {
            Button(photo == nil ? L10n.text("识别失败，点击重试") : L10n.text("照片识别失败，返回实时扫描"), action: reset)
                .buttonStyle(.borderedProminent)
        } else if let reading = output.reading, let catalog {
            if let chart = reading.chart, photo == nil {
                Button { savePhoto(reading, chart: chart, catalog: catalog) } label: {
                    Circle().fill(.white).frame(width: 52, height: 52).padding(5)
                        .overlay(Circle().stroke(.white, lineWidth: 3))
                        .overlay { if saving { ProgressView() } }
                }.disabled(saving).accessibilityLabel("保存成绩照片").padding(.bottom, 12)
                    .transition(.scale.combined(with: .opacity))
            }
            ScanResultCard(player: player, catalog: catalog, reading: reading) { entry = $0 }
                .padding(.horizontal, sideways ? 20 : 2)
                .padding(.bottom, sideways ? 8 : 28)
                .id(resultID)
                .transition(resultTransition)
        } else if permission == .denied || permission == .restricted || cameraFailed || catalog == nil || (models.installed == nil && !models.restoring) {
            VStack(spacing: 12) {
                if permission == .denied || permission == .restricted || cameraFailed {
                    Text("相机不可用，仍可从相册选择照片。").font(.subheadline)
                    if cameraFailed {
                        Button("重试相机") { cameraFailed = false }
                    } else if let settings = URL(string: UIApplication.openSettingsURLString) {
                        Button("前往设置") { openURL(settings) }
                    }
                    Button(cabinetText("input.header")) { destination = "" }
                }
                if catalog == nil || (models.installed == nil && !models.restoring) {
                    NavigationLink {
                        StaticDataPage(scan: catalog != nil)
                    } label: {
                        Label(catalog == nil ? L10n.text("下载歌曲数据") : L10n.text("下载扫描模型"), systemImage: "arrow.down.circle.fill")
                            .frame(maxWidth: .infinity)
                    }
                }
            }
            .padding(16)
            .background(.regularMaterial, in: .rect(cornerRadius: 20))
        }
    }

    private func readFrame(_ data: ScanFrame, direction: ScannerPhysicalOrientation) async {
        guard live, direction == orientation.orientation else { return }
        let id = generation
        let input = source
        do {
            let result = try await recognizer.read(data, input: input)
            guard live, id == generation, input == source else { return }
            if let token = result.code {
                lastSeen = .now
                if token != suppressed { code = token }
            } else if Date.now.timeIntervalSince(lastSeen) > 1.5 {
                code = nil
                suppressed = nil
            }
            output = result
        } catch {
            if live && generation == id { failed = true }
        }
    }

    private func readPhoto(_ item: PhotosPickerItem) async {
        clearReading()
        processing = true
        defer { if photo == item { processing = false } }
        do {
            guard let data = try await item.loadTransferable(type: Data.self) else { throw ScannerFailure.invalidImage }
            try Task.checkCancellation()
            guard photo == item else { return }
            let input = source
            let result = try await recognizer.read(.encoded(data), input: input)
            try Task.checkCancellation()
            guard photo == item else { return }
            if result.code == nil && result.reading == nil && input.catalog != nil && input.installation != nil {
                reset()
                feedback = L10n.text("未识别到匹配歌曲，请重新扫描")
                return
            }
            output = result
            code = result.code
        } catch {
            if !Task.isCancelled && photo == item { failed = true }
        }
    }

    private func clearReading() {
        generation = UUID()
        output = ScanOutput()
        code = nil
        suppressed = nil
        failed = false
    }

    private func reset() {
        clearReading()
        photo = nil
        processing = false
        recognizer = ScanRecognizer()
    }

    private func savePhoto(_ reading: IosScanReading, chart: CatalogChart, catalog: InstalledCatalog) {
        guard !saving else { return }
        let direction = orientation.orientation
        let context = IosSongDetail(profile: player, song: reading.song, catalog: catalog)
        let sheet = DetailSheet(context: context, chart: chart)
        let draft = ScanReviewItem(sheet: sheet, reading: reading).draft
        let title = context.displayTitle
        let tags = [player.game.label, title, "LV" + sheet.level, sheet.difficulty.uppercased(),
                    sheet.type.uppercased(), draft.value, draft.rank].filter { !$0.isEmpty && $0 != "—" }
        saving = true
        Task {
            defer { saving = false }
            guard let original = try? await capture.takePhoto(orientation: direction) else {
                feedback = L10n.text("拍照失败，请重试。")
                return
            }
            let permission = await PHPhotoLibrary.requestAuthorization(for: .addOnly)
            guard permission == .authorized || permission == .limited else {
                feedback = L10n.text("请在设置中允许保存照片。")
                return
            }
            do {
                let data = try await ScanPhoto.tag(original, title: title, tags: tags)
                try await PHPhotoLibrary.shared().performChanges {
                    PHAssetCreationRequest.forAsset().addResource(with: .photo, data: data, options: nil)
                }
                feedback = L10n.text("照片已保存")
            } catch { feedback = L10n.text("照片保存失败") }
        }
    }
}
