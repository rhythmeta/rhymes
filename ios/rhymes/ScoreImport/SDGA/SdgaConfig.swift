import Foundation

/// Deployment values for the international-server (`SDGA`) import.
///
/// Supplied as the build-time `sdga.json` resource, matching the Android
/// `MAIMAID_SDGA` / `local-secrets/sdga.json` schema. A missing or malformed
/// value yields an empty configuration and the screen reports missing config
/// instead of trying to open sockets.
nonisolated struct SdgaConfig: Sendable, Equatable {
  let titleServerURL: String
  let aesKey: String
  let aesIV: String
  let obfuscateParam: String
  let commonKey: String
  let aimeHost: String
  let aimePort: Int
  let gameVersion: String
  let gameID: String
  let keychip: String
  let placeID: Int
  let regionID: Int

  static let empty = SdgaConfig(
    titleServerURL: "", aesKey: "", aesIV: "", obfuscateParam: "", commonKey: "",
    aimeHost: "", aimePort: 22345, gameVersion: "1.65", gameID: "SDGA",
    keychip: "", placeID: 0, regionID: 0)

  /// The title server only needs transport secrets; cabinet values come from
  /// the bundled places catalog. The AES key is 32 characters (AES-256) and
  /// the AiMeDB key is exactly 16 bytes (AES-128).
  var isComplete: Bool {
    !titleServerURL.isEmpty && aesKey.count == 32 && aesIV.count == 16
      && !obfuscateParam.isEmpty && commonKey.count == 16 && !aimeHost.isEmpty
  }

  /// The servlet base always ends with `/`; each API appends only its own hash.
  var servletBase: String {
    titleServerURL.hasSuffix("/") ? titleServerURL : titleServerURL + "/"
  }

  static let current: SdgaConfig = {
    guard let url = Bundle.main.url(forResource: "sdga", withExtension: "json"),
      let data = try? Data(contentsOf: url),
      let file = try? JSONDecoder().decode(File.self, from: data)
    else { return .empty }
    return SdgaConfig(
      titleServerURL: file.titleServerUrl ?? "",
      aesKey: file.aesKey ?? "",
      aesIV: file.aesIv ?? "",
      obfuscateParam: file.obfuscateParam ?? "",
      commonKey: file.commonKey ?? "",
      aimeHost: file.aimeHost ?? "",
      aimePort: file.aimePort ?? 22345,
      gameVersion: file.gameVersion ?? "1.65",
      gameID: file.gameId ?? "SDGA",
      keychip: file.keychip ?? "",
      placeID: file.placeId ?? 0,
      regionID: file.regionId ?? 0)
  }()

  private struct File: Decodable {
    let titleServerUrl: String?
    let aesKey: String?
    let aesIv: String?
    let obfuscateParam: String?
    let commonKey: String?
    let aimeHost: String?
    let aimePort: Int?
    let gameVersion: String?
    let gameId: String?
    let keychip: String?
    let placeId: Int?
    let regionId: Int?
  }
}
