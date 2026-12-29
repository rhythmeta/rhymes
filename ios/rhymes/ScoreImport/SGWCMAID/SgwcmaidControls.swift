import Shared
import SwiftUI

struct SgwcmaidControls: View {
    let session: ScoreImportSession
    let player: Profile
    let catalog: InstalledCatalog
    @Environment(AppStore.self) private var store
    @State private var name: String?
    @Binding var code: String
    @State private var province = SgwcmaidKeychipStore.shared.selectedProvinceID
    @State private var confirm = false
    @State private var issue: String?

    var body: some View {
        if let name {
            Section {
                HStack(spacing: 12) {
                    ImportIcon(symbol: "person.fill", tint: .green)
                    Text(name.isEmpty ? cabinetText("bound.unknown") : name)
                    Spacer()
                    Button(cabinetText("action.unbind")) { confirm = true }.buttonStyle(.borderless)
                }
                ImportActionRow(title: cabinetText("action.quick"), symbol: "arrow.triangle.2.circlepath", tint: .blue) {
                    session.start(player, catalog: catalog, store: store)
                }
            } header: { Text(cabinetText("bound.header")) } footer: {
                Text(cabinetText("rival"))
            }
            .alert(cabinetText("confirm"), isPresented: $confirm) {
                Button(cabinetText("cancel"), role: .cancel) {}
                Button(cabinetText("action.unbind"), role: .destructive) {
                    do {
                        try SgwcmaidService.unbind(player.id)
                        self.name = nil
                        session.clearNotice()
                    } catch { issue = cabinetText("unbindFailure") }
                }
            } message: { Text(cabinetText("unbindNotice")) }
        }
        let regions = SgwcmaidKeychipCatalog.bundled.provinces
        if !regions.isEmpty {
            Section {
                Picker(selection: $province) {
                    Text(cabinetText("region.auto")).tag(Int?.none)
                    ForEach(regions) { Text($0.name).tag(Optional($0.id)) }
                } label: {
                    HStack(spacing: 12) {
                        ImportIcon(symbol: "mappin.and.ellipse", tint: .secondary)
                        Text(cabinetText("region.title"))
                    }
                }
                .tint(.secondary)
                .onChange(of: province) { SgwcmaidKeychipStore.shared.selectedProvinceID = province }
            } header: { Text(cabinetText("region.header")) }
        }
        let token = SgwcmaidCode.extract(code)
        Section {
            TextField(cabinetText("placeholder"), text: $code, axis: .vertical)
                .lineLimit(3...6).font(.body.monospaced())
                .textInputAutocapitalization(.characters).autocorrectionDisabled()
                .onChange(of: code) { if code.count > 8192 { code = String(code.prefix(8192)) } }
            ImportActionRow(title: cabinetText("action.import"), symbol: "arrow.down.circle.fill", tint: .green) {
                if let token { session.start(player, catalog: catalog, code: token, store: store) }
            }.disabled(token == nil).opacity(token == nil ? 0.5 : 1)
        } header: { Text(cabinetText("input.header")) } footer: {
            Text(cabinetText("input.footer"))
            if !code.isEmpty && token == nil {
                Text(cabinetText("invalid")).foregroundStyle(.red)
            } else {
                Text(cabinetText(name == nil ? "bind" : "rebind"))
            }
        }
        .task {
            do { name = try SgwcmaidService.binding(player.id)?.name }
            catch { issue = cabinetText("readFailure") }
        }
        .alert("SGWCMAID", isPresented: Binding(get: { issue != nil }, set: { if !$0 { issue = nil } })) {
            Button(cabinetText("ok"), role: .cancel) {}
        } message: { Text(issue ?? "") }
    }
}
