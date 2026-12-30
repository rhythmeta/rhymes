import Shared
import SwiftUI

/// SDGA credential, cabinet-region, exit-address and saved-credential controls
/// embedded in the shared `ScoreImportPage`.
struct SdgaControls: View {
  let session: ScoreImportSession
  let player: Profile
  let catalog: InstalledCatalog
  @Bindable var model: SdgaModel
  @Environment(AppStore.self) private var store
  @State private var confirmForget = false
  @FocusState private var focused: Field?

  private enum Field {
    case card
    case extra
  }

  var body: some View {
    Group {
      if !SdgaConfig.current.isComplete {
        missingConfiguration
      } else {
        egressSection
        regionSection
        savedSection
        inputSection
        importButton
      }
    }
  }

  private var missingConfiguration: some View {
    Section {
      HStack(alignment: .top, spacing: 12) {
        ImportIcon(symbol: "exclamationmark.triangle.fill", tint: .orange)
        VStack(alignment: .leading, spacing: 2) {
          Text("当前客户端缺少 SDGA 配置")
          Text("无法进行国际服导入，请使用包含部署配置的客户端版本。")
            .font(.footnote).foregroundStyle(.secondary)
        }
      }
    }
  }

  private var egressSection: some View {
    Section {
      Button {
        Task { await model.loadEgress(force: true) }
      } label: {
        HStack(spacing: 12) {
          ImportIcon(symbol: "globe", tint: .blue)
          VStack(alignment: .leading, spacing: 2) {
            Text(egressTitle).font(.body.monospaced()).foregroundStyle(.primary)
            if let subtitle = egressSubtitle {
              Text(subtitle).font(.footnote).foregroundStyle(.secondary)
            }
          }
          Spacer()
          if model.egressLoading {
            ProgressView()
          } else {
            Image(systemName: "arrow.clockwise")
              .font(.subheadline.bold()).foregroundStyle(.secondary)
              .accessibilityHidden(true)
          }
        }
        .contentShape(.rect)
      }
      .buttonStyle(.plain)
      .disabled(model.egressLoading)
    } header: {
      Text("网络出口")
    } footer: {
      Text("国际服会按地区限制访问，请确认当前出口后再试。")
    }
  }

  private var egressTitle: String {
    if let egress = model.egress { return egress.address }
    if model.egressLoading { return L10n.text("正在检查出口地址…") }
    if model.egressFailed { return L10n.text("无法读取出口地址") }
    return L10n.text("正在检查出口地址…")
  }

  private var egressSubtitle: String? {
    guard let egress = model.egress else { return nil }
    var parts: [String] = []
    if let code = egress.countryCode, !code.isEmpty {
      parts.append("\(RegionNames.displayName(code)) (\(code))")
    }
    if let isp = egress.isp, !isp.isEmpty { parts.append(isp) }
    return parts.isEmpty ? nil : parts.joined(separator: " · ")
  }

  @ViewBuilder private var regionSection: some View {
    if !model.countries.isEmpty {
      Section {
        Picker(selection: Binding(
          get: { model.country },
          set: { value in
            model.selectCountry(value)
            session.clearNotice()
          }
        )) {
          Text("自动（全部地区）").tag(String?.none)
          ForEach(model.countries, id: \.self) { code in
            Text(RegionNames.displayName(code)).tag(Optional(code))
          }
        } label: {
          SettingsRowLabel(title: L10n.text("国家或地区"), icon: "globe.asia.australia.fill", color: .indigo)
        }
        .pickerStyle(.menu)
        .tint(.secondary)

        if !model.places.isEmpty {
          Picker(selection: Binding(
            get: { model.placeID },
            set: { value in
              model.selectPlace(value)
              session.clearNotice()
            }
          )) {
            Text("自动（全部机厅）").tag(Int?.none)
            ForEach(model.places) { place in
              Text(place.displayName).tag(Optional(place.placeID))
            }
          } label: {
            SettingsRowLabel(title: L10n.text("机厅"), icon: "mappin.and.ellipse", color: .teal)
          }
          .pickerStyle(.menu)
          .tint(.secondary)
        }
      } header: {
        Text("机台地区")
      } footer: {
        Text("自动会轮换全部地区和机厅；选择具体地区时优先使用该地区的机台。")
      }
    }
  }

  @ViewBuilder private var savedSection: some View {
    if let saved = model.saved {
      Section {
        HStack(spacing: 12) {
          ImportIcon(symbol: "person.fill", tint: .green)
          VStack(alignment: .leading, spacing: 2) {
            Text(saved.playerName.isEmpty ? L10n.text("已保存的玩家") : saved.playerName)
            Text(savedSubtitle(saved))
              .font(.footnote.monospaced()).foregroundStyle(.secondary)
              .lineLimit(1).truncationMode(.middle)
          }
          Spacer(minLength: 0)
        }
        Button {
          focused = nil
          session.startSDGASaved(player, catalog: catalog, store: store)
        } label: {
          Label("快速导入", systemImage: "arrow.triangle.2.circlepath")
            .bold().frame(maxWidth: .infinity)
        }
        .buttonStyle(.borderedProminent).controlSize(.large)
        .padding(.vertical, 4)
        Button(role: .destructive) {
          confirmForget = true
        } label: {
          Label("忘记凭据", systemImage: "unlink")
        }
      } header: {
        Text("已保存的凭据")
      } footer: {
        Text("凭据加密保存在本机，仅用于当前档案快速导入。")
      }
      .alert("忘记已保存的凭据？", isPresented: $confirmForget) {
        Button("取消", role: .cancel) {}
        Button("忘记凭据", role: .destructive) {
          model.forget(profileID: player.id)
          session.clearNotice()
        }
      } message: {
        Text("仅删除当前档案保存的卡片凭据，已导入的成绩不受影响。")
      }
    }
  }

  private func savedSubtitle(_ saved: SdgaSavedCredential) -> String {
    [saved.masked, saved.extra]
      .filter { !$0.isEmpty }
      .joined(separator: " · ")
  }

  private var inputSection: some View {
    Section {
      TextField(L10n.text("IDm 或 Access Code"), text: $model.card, axis: .vertical)
        .lineLimit(1...2)
        .font(.body.monospaced())
        .textInputAutocapitalization(.characters)
        .autocorrectionDisabled()
        .focused($focused, equals: .card)
        .onChange(of: model.card) { _, value in
          if value.count > 128 { model.card = String(value.prefix(128)) }
          session.clearNotice()
        }
      TextField(model.extraLabel, text: $model.extra)
        .font(.body.monospaced())
        .textInputAutocapitalization(.characters)
        .autocorrectionDisabled()
        .focused($focused, equals: .extra)
        .onChange(of: model.extra) { _, value in
          if value.count > 64 { model.extra = String(value.prefix(64)) }
          session.clearNotice()
        }
    } header: {
      Text("卡片凭据")
    } footer: {
      VStack(alignment: .leading, spacing: 4) {
        Text("16 位 IDm 或 20 位 Access Code。PMm / M1 UID 可填在第二个输入框，Aime 卡可留空。")
        let trimmed = model.card.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmed.isEmpty && !model.isCardValid {
          Text("无法识别凭据，请输入 16 位 IDm 或 20 位 Access Code。")
            .foregroundStyle(.red)
        }
      }
    }
  }

  private var importButton: some View {
    Section {
      Button {
        focused = nil
        session.startSDGA(
          player, catalog: catalog, card: model.card, extra: model.extra, store: store)
      } label: {
        Label("导入成绩", systemImage: "arrow.down.circle.fill")
          .bold().frame(maxWidth: .infinity)
      }
      .buttonStyle(.borderedProminent).controlSize(.large)
      .disabled(!model.isCardValid)
      .padding(.vertical, 6)
    }
  }
}
