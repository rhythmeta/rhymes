import Foundation

/// A login credential accepted by the international AiMeDB.
///
/// `IDm [PMm]` for FeliCa cards and `AccessCode [M1 UID]` for Aime/Mifare
/// cards. Separators are stripped before matching, and the cleaned lengths
/// never overlap, so one pass tells the two shapes apart.
nonisolated enum SdgaCredential: Sendable, Equatable {
  case idm(String, pmm: String?)
  case accessCode(String, uid: String?)

  static let defaultPMM = "00F1000000014300"
  private static let aimeCardPrefix = "012E"

  /// The two fields joined the way the protocol expects.
  var requestValue: String {
    switch self {
    case .idm(let idm, let pmm): pmm.map { "\(idm) \($0)" } ?? idm
    case .accessCode(let code, let uid): uid.map { "\(code) \($0)" } ?? code
    }
  }

  /// Non-`012E` FeliCa media each carry their own PMm.
  static func needsPMM(_ idm: String) -> Bool {
    !clean(idm).uppercased().hasPrefix(aimeCardPrefix)
  }

  /// The PMm actually sent: the card's own, the Aime default, or an error.
  static func pmm(for idm: String, provided: String?) throws -> String {
    if let provided, !provided.isEmpty { return provided }
    guard !needsPMM(idm) else { throw ScoreImportError(code: "sdga_pmm_required") }
    return defaultPMM
  }

  static func clean(_ value: String) -> String {
    value.filter { !$0.isWhitespace && !":,;/|-".contains($0) }
  }

  static func parse(_ raw: String) -> SdgaCredential? {
    let text = clean(raw)
    let chars = Array(text)
    if chars.count == 16 || chars.count == 32,
      chars.allSatisfy({ $0.isASCII && $0.isHexDigit })
    {
      let idm = String(chars.prefix(16)).uppercased()
      let pmm = chars.count == 32 ? String(chars.suffix(16)).uppercased() : nil
      return .idm(idm, pmm: pmm)
    }
    if chars.count == 20 || chars.count == 28,
      chars.prefix(20).allSatisfy({ $0.isASCII && $0.isNumber }),
      chars.suffix(chars.count - 20).allSatisfy({ $0.isASCII && $0.isHexDigit })
    {
      let code = String(chars.prefix(20))
      let uid = chars.count == 28 ? String(chars.suffix(8)).uppercased() : nil
      return .accessCode(code, uid: uid)
    }
    return nil
  }
}
