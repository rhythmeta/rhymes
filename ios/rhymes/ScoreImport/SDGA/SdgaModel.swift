import Foundation
import Observation

/// Page state for one SDGA import visit.
///
/// Owned by `ScoreImportSession` so typed credentials survive the brief
/// progress state while an import is running and remain available to retry
/// after a failure. The country/arcade choices and the seen credential are
/// persisted outside the view.
@MainActor
@Observable
final class SdgaModel {
  var card = ""
  var extra = ""
  private(set) var saved: SdgaSavedCredential?
  private(set) var country: String?
  private(set) var placeID: Int?
  private(set) var egress: SdgaEgress?
  private(set) var egressLoading = false
  private(set) var egressFailed = false

  @ObservationIgnored private let catalog = SdgaPlacesCatalog.bundled
  @ObservationIgnored private let store = SdgaPlaceStore.shared

  init() {
    let storedCountry = store.country
    country = storedCountry.flatMap { catalog.countries.contains($0) ? $0 : nil }
    if let storedPlace = store.placeID,
      catalog.places(in: country).contains(where: { $0.placeID == storedPlace })
    {
      placeID = storedPlace
    } else {
      placeID = nil
    }
  }

  var countries: [String] { catalog.countries }

  var places: [SdgaPlace] {
    catalog.places(in: country).sorted { $0.displayName < $1.displayName }
  }

  /// Second field label follows whatever the first field looks like.
  var extraLabel: String {
    switch SdgaCredential.parse(card) {
    case .idm: L10n.text("PMm（16 位，Aime 卡可留空）")
    case .accessCode: L10n.text("M1 UID（8 位，可选）")
    case nil: L10n.text("PMm / M1 UID（可选）")
    }
  }

  var isCardValid: Bool { SdgaCredential.parse(card) != nil }

  func loadSaved(profileID: String) {
    saved = SdgaService.credential(for: profileID)
  }

  func selectCountry(_ value: String?) {
    country = value
    placeID = nil
    store.country = value
    store.placeID = nil
  }

  func selectPlace(_ value: Int?) {
    placeID = value
    store.placeID = value
  }

  func forget(profileID: String) {
    SdgaService.forget(profileID: profileID)
    saved = nil
  }

  func clearCredential() {
    card = ""
    extra = ""
  }

  func loadEgress(force: Bool = false) async {
    guard !egressLoading else { return }
    if !force, egress != nil { return }
    egressLoading = true
    defer { egressLoading = false }
    let value = await SdgaEgressService.fetch()
    egress = value
    egressFailed = value == nil
  }
}
