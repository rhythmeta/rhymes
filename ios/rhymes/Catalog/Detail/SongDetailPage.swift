import Shared
import SwiftUI

struct SongDetailPage: View {
    let song: DetailSong
    @Environment(AppStore.self) private var store
    @Environment(\.colorScheme) private var colorScheme
    @State private var selectedType: String
    @State private var previewing = false
    @State private var toast = DetailToast()
    @State private var ambient: Color?
    private var game: Game { song.context.profile.game }

    init(song: DetailSong, preferredType: String?) {
        self.song = song
        let types = song.sheets.map { $0.type.lowercased() }
        let requested = preferredType?.lowercased()
        let fallback = types.contains("dx") ? "dx" : types.contains("std") ? "std" : types.first ?? ""
        _selectedType = State(initialValue: types.first { $0 == requested } ?? fallback)
    }

    private var filteredSheets: [DetailSheet] {
        guard game == .maimai else { return Array(song.sheets.reversed()) }
        let sheets = song.sheets.filter { $0.type.lowercased() == selectedType }
        return sheets.sorted {
            let left = ThemeUtils.difficultyOrder($0.difficulty)
            let right = ThemeUtils.difficultyOrder($1.difficulty)
            if left != right { return left > right }
            return ($0.ratingLevel ?? 0) > ($1.ratingLevel ?? 0)
        }
    }

    private var availableTypes: [String] {
        Array(Set(song.sheets.map { $0.type.lowercased() })).sorted().reversed()
    }


    private func chartMainVersion(for type: String) -> String? {
        let charts = song.sheets.filter { $0.type.lowercased() == type && $0.chart.version != nil }
        let primary = charts.filter { $0.difficulty.lowercased() != "remaster" }
        let order = song.context.catalog.versions.options(game: game)
        return (primary.isEmpty ? charts : primary).compactMap { $0.chart.version }
            .max { (order.firstIndex(of: $0) ?? -1) < (order.firstIndex(of: $1) ?? -1) } ?? song.version
    }

    private func navigationTitle(for sheets: [DetailSheet]) -> String {
        guard game == .maimai else { return song.displayTitle }
        let sheetId = sheets.first?.songId ?? 0
        let displayId = sheetId > 0 ? sheetId : song.songId
        return displayId > 0 ? "#\(String(displayId))" : ""
    }

    var body: some View {
        let sheets = filteredSheets
        let version = chartMainVersion(for: selectedType)
        ScrollView {
            VStack(spacing: 0) {
                SongDetailHero(song: song, onCopy: copy)
                VStack(spacing: 20) {
                    SongMetadataSection(song: song, version: version)
                    if game != .ongeki { SongAliasSection(song: song) }
                    SongLinksSection(song: song)
                    if game == .maimai && !sheets.isEmpty { chartTypeSection }
                    VStack(spacing: 12) {
                        ForEach(sheets) { sheet in
                            ChartCard(sheet: sheet, mainChartVersion: version)
                        }
                    }
                }
                .padding(.horizontal, 20)
                .padding(.top, 24)
                .padding(.bottom, 40)
            }
        }
        .background((ambient ?? Color(.systemBackground)).ignoresSafeArea())
        .navigationTitle(navigationTitle(for: sheets))
        .navigationBarTitleDisplayMode(.inline)
        .navigationDestination(isPresented: $previewing) {
            if let sheet = sheets.first {
                let source = PreviewSource(detail: song, type: sheet.type, store: store)
                if game == .maimai {
                    MaiChartPreviewView(source: source)
                } else {
                    ChuniChartPreviewView(source: source)
                }
            }
        }
        .toolbar {
            if game != .ongeki && !sheets.isEmpty {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("chart.preview.title", systemImage: "play") { previewing = true }
                        .labelStyle(.iconOnly).tint(.primary)
                }
            }
            ToolbarItem(placement: .topBarTrailing) {
                Button("song.detail.action.favorite", systemImage: store.favorites(game).contains(song.id) ? "heart.fill" : "heart") {
                    store.toggle(song.raw, game: game)
                    UIImpactFeedbackGenerator(style: .medium).impactOccurred()
                }
                .labelStyle(.iconOnly).tint(.primary)
            }
        }
        .modifier(DetailToastModifier(toast: toast))
        .task(id: song.url?.absoluteString.appending(colorScheme == .dark ? ":dark" : ":light")) {
            let color = await JacketPalette.color(for: song.url, dark: colorScheme == .dark)
            if !Task.isCancelled { ambient = color }
        }
    }

    private func copy(_ text: String) {
        UIPasteboard.general.string = text
        toast.show(L10n.text("已复制"))
    }

    // MARK: - Chart Type

    private var chartTypeLabel: String {
        String(localized: "song.detail.chartType")
    }

    private var currentChartTypeText: String {
        localizedChartType(selectedType)
    }

    private var currentChartTypeAccessibilityText: String {
        guard availableTypes.count > 1,
              let version = chartTypeVersionAbbreviation(for: selectedType) else {
            return currentChartTypeText
        }

        return "\(currentChartTypeText)，\(version)"
    }

    private var currentChartTypeColor: Color {
        ThemeUtils.badgeColorForChartType(selectedType, colorScheme)
    }

    private func localizedChartType(_ type: String) -> String {
        switch type.lowercased() {
        case "dx":
            return String(localized: "scanner.chart.dx")
        case "std":
            return String(localized: "scanner.chart.std")
        default:
            return type.uppercased()
        }
    }

    private func chartTypeVersionAbbreviation(for type: String) -> String? {
        chartMainVersion(for: type).map { song.badge($0) }
    }

    private func chartTypePickerTitle(_ type: String) -> String {
        let localizedType = localizedChartType(type)
        guard type.lowercased() == selectedType,
              let version = chartTypeVersionAbbreviation(for: type) else {
            return localizedType
        }

        return "\(localizedType) / \(version)"
    }

    private var chartTypeSection: some View {
        VStack(alignment: .leading, spacing: 0) {
            if availableTypes.count > 1 {
                typePicker
            } else {
                readOnlyChartTypeIndicator
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityLabel("\(chartTypeLabel)，\(currentChartTypeAccessibilityText)")
    }

    private var typePicker: some View {
        Picker("plate.menu.version", selection: $selectedType) {
            ForEach(availableTypes, id: \.self) { type in
                Text(chartTypePickerTitle(type)).tag(type)
            }
        }
        .pickerStyle(.segmented)
        .tint(currentChartTypeColor)
    }

    private var readOnlyChartTypeIndicator: some View {
        HStack(spacing: 10) {
            Circle()
                .fill(currentChartTypeColor)
                .frame(width: 10, height: 10)

            Text(currentChartTypeText)
                .font(.system(size: 15, weight: .semibold, design: .rounded))
                .foregroundStyle(.primary)

            Spacer()
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 12)
        .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 12))
        .overlay(
            RoundedRectangle(cornerRadius: 12)
                .strokeBorder(currentChartTypeColor.opacity(0.18), lineWidth: 1)
        )
    }

}
