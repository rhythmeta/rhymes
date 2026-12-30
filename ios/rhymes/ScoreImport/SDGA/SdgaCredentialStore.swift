import Foundation
import Shared

/// The card credential a profile last imported with.
///
/// It is a card credential rather than a session token, so it lives in the
/// device Keychain, never syncs, and is bound to the rhymes profile id.
nonisolated struct SdgaSavedCredential: Codable, Equatable, Sendable {
  let card: String
  let extra: String
  let playerName: String

  /// Display form that keeps only the head and tail of the card number.
  var masked: String {
    card.count <= 8 ? card : "\(card.prefix(4))…\(card.suffix(4))"
  }
}

nonisolated enum SdgaCredentialStore {
  private static let prefix = "sdga.credential."

  static func credential(for profileID: String) -> SdgaSavedCredential? {
    let secret: StoredSecret
    do {
      secret = try RhythmetaKeychain().read(key: prefix + profileID)
    } catch {
      return nil
    }
    guard let json = secret.value,
      let data = json.data(using: .utf8),
      let saved = try? JSONDecoder().decode(SdgaSavedCredential.self, from: data),
      !saved.card.isEmpty
    else { return nil }
    return saved
  }

  static func save(_ credential: SdgaSavedCredential, for profileID: String) {
    guard !credential.card.isEmpty, let data = try? JSONEncoder().encode(credential) else {
      return
    }
    try? RhythmetaKeychain().write(
      key: prefix + profileID, value: String(decoding: data, as: UTF8.self))
  }

  static func clear(for profileID: String) {
    try? RhythmetaKeychain().write(key: prefix + profileID, value: nil)
  }
}
