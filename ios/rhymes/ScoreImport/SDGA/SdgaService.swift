import Foundation
import Shared

/// Imports international-server (`SDGA`) scores from a card credential.
///
/// The pipeline is: credential → AiMeDB (card → account) → title-server login
/// → paginated `GetUserMusicApi` → the shared maimai score decoder. The last
/// step is the same code the China cabinet import uses, so decoding and
/// applying are region independent.
@MainActor
enum SdgaService {
  /// Cabinets are tried in this order: the known-good build-time cabinet
  /// first, then the pool rotated by the cursor. Dead keychips are common in
  /// the catalog, so a transport failure is retried on the next cabinet.
  nonisolated static func plan(
    catalog: SdgaPlacesCatalog, country: String?, placeID: Int?, cursor: Int,
    fallback: SdgaCabinet?
  ) -> [SdgaCabinet] {
    let pool = catalog.cabinets(country: country, placeID: placeID)
      .reduce(into: [SdgaCabinet]()) { unique, cabinet in
        if !unique.contains(where: { $0.keychip == cabinet.keychip }) { unique.append(cabinet) }
      }
    let offset = pool.isEmpty ? 0 : ((cursor % pool.count) + pool.count) % pool.count
    let rotated = Array(pool.dropFirst(offset) + pool.prefix(offset))
      .filter { $0.keychip != fallback?.keychip }
    guard let fallback else { return Array(rotated.prefix(4)) }
    let explicit = !(country ?? "").isEmpty || placeID != nil
    let ordered =
      explicit
      ? Array(rotated.prefix(1)) + [fallback] + rotated.dropFirst()
      : [fallback] + rotated
    return Array(ordered.prefix(4))
  }

  static func credential(for profileID: String) -> SdgaSavedCredential? {
    SdgaCredentialStore.credential(for: profileID)
  }

  static func forget(profileID: String) {
    SdgaCredentialStore.clear(for: profileID)
  }

  static func fetch(
    _ profile: Profile, card: String, extra: String
  ) async throws -> SdgaFetchedMusic {
    guard profile.game == .maimai, profile.server == .intl else {
      throw ScoreImportError(code: "profile_ineligible")
    }
    guard let raw = requestValue(card: card, extra: extra) else {
      throw ScoreImportError(code: "sdga_invalid_credential")
    }
    return try await fetch(profile, rawCredential: raw)
  }

  /// Re-imports with the credential remembered from the last success.
  static func fetchSaved(_ profile: Profile) async throws -> SdgaFetchedMusic {
    guard profile.game == .maimai, profile.server == .intl else {
      throw ScoreImportError(code: "profile_ineligible")
    }
    guard let saved = credential(for: profile.id) else {
      throw ScoreImportError(code: "sdga_no_saved_credential")
    }
    let raw = saved.extra.isEmpty ? saved.card : "\(saved.card) \(saved.extra)"
    return try await fetch(profile, rawCredential: raw)
  }

  private static func fetch(
    _ profile: Profile, rawCredential: String
  ) async throws -> SdgaFetchedMusic {
    let config = SdgaConfig.current
    guard config.isComplete else { throw ScoreImportError(code: "sdga_not_configured") }
    guard let credential = SdgaCredential.parse(rawCredential) else {
      throw ScoreImportError(code: "sdga_invalid_credential")
    }
    // Validate the PMm before opening a socket so a malformed credential costs
    // no cabinet.
    if case .idm(let idm, let pmm) = credential {
      _ = try SdgaCredential.pmm(for: idm, provided: pmm)
    }

    let catalog = SdgaPlacesCatalog.bundled
    let storedCountry = SdgaPlaceStore.shared.country
    let country = storedCountry.flatMap { catalog.countries.contains($0) ? $0 : nil }
    let storedPlace = SdgaPlaceStore.shared.placeID
    let placeID = storedPlace.flatMap { id in
      catalog.places(in: country).contains { $0.placeID == id } ? id : nil
    }
    let fallback: SdgaCabinet? =
      if !config.keychip.isEmpty, config.placeID > 0, config.regionID > 0 {
        SdgaCabinet(
          keychip: config.keychip.filter { $0.isLetter || $0.isNumber },
          placeID: config.placeID, regionID: config.regionID)
      } else {
        nil
      }
    let cabinetList = plan(
      catalog: catalog, country: country, placeID: placeID,
      cursor: SdgaPlaceStore.shared.cursor, fallback: fallback)
    guard !cabinetList.isEmpty else { throw ScoreImportError(code: "sdga_no_cabinet") }

    let aime = SdgaAimeDBClient(config: config)
    let game = SdgaGameClient(config: config)
    var attempted = 0
    var loginRejections = 0
    var lastError: Error?

    for cabinet in cabinetList {
      try Task.checkCancellation()
      attempted += 1
      let account: SdgaAimeAccount
      do {
        account = try await aime.resolve(credential, cabinet: cabinet)
      } catch is CancellationError {
        throw CancellationError()
      } catch let error as ScoreImportError {
        let transport =
          error.code == "sdga_network" || error.code == "sdga_no_response"
          || error.code == "sdga_timeout"
        guard transport, attempted < 2 else { throw error }
        lastError = error
        continue
      }
      SdgaPlaceStore.shared.advanceCursor(by: attempted)
      let fetched: SdgaFetchedMusic
      do {
        let raw = try await game.fetchMusic(account: account, cabinet: cabinet)
        fetched = SdgaFetchedMusic(
          music: raw.music, userID: raw.userID, playerName: raw.playerName,
          rawCredential: rawCredential)
      } catch is CancellationError {
        throw CancellationError()
      } catch let error as ScoreImportError {
        // A rejected login can be a cabinet-side problem (a blocked clientId),
        // so try exactly one more cabinet — but never loop on the player's
        // account, which each rejected login counts against.
        let retryable = error.code.hasPrefix("game_login_") && loginRejections == 0
        guard retryable else { throw error }
        loginRejections += 1
        lastError = error
        continue
      }
      return fetched
    }
    throw lastError ?? ScoreImportError(code: "sdga_no_cabinet")
  }

  /// Stores the credential only after a successful import, never on a failed
  /// attempt. `raw` is already in the `card [extra]` form.
  static func remember(profileID: String, rawCredential: String, playerName: String) {
    let trimmed = rawCredential.trimmingCharacters(in: .whitespacesAndNewlines)
    let parts = trimmed.split(maxSplits: 1, whereSeparator: { $0.isWhitespace }).map(String.init)
    guard let card = parts.first, !card.isEmpty else { return }
    let extra = parts.count > 1 ? parts[1] : ""
    SdgaCredentialStore.save(
      SdgaSavedCredential(card: card, extra: extra, playerName: playerName),
      for: profileID)
  }

  /// Joins the two input fields into `IDm [PMm]` / `AccessCode [M1 UID]`.
  /// A pasted combined value in the first field is passed through.
  private nonisolated static func requestValue(card: String, extra: String) -> String? {
    let trimmedCard = card.trimmingCharacters(in: .whitespacesAndNewlines)
    let trimmedExtra = extra.trimmingCharacters(in: .whitespacesAndNewlines)
    if trimmedCard.isEmpty { return nil }
    if trimmedCard.contains(" ") { return trimmedCard }
    return trimmedExtra.isEmpty ? trimmedCard : "\(trimmedCard) \(trimmedExtra)"
  }
}
