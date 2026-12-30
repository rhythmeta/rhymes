import Foundation

/// The public exit address the title server will see, plus what the provider
/// reports about it.
nonisolated struct SdgaEgress: Sendable, Equatable {
  let address: String
  /// ISO-3166 alpha-2, when known.
  let countryCode: String?
  let isp: String?
}

/// Reads the exit address once per screen visit.
///
/// The international endpoints are region filtered, so seeing the address and
/// its carrier is the first thing to check when an import fails. This is
/// informational only and never decides whether the import may run.
nonisolated enum SdgaEgressService {
  static func fetch() async -> SdgaEgress? {
    if let value = await fetchJSON("https://ipwho.is/") { return value }
    if let value = await fetchJSON("https://api.ip.sb/geoip") { return value }
    return await fetchTrace()
  }

  private static func fetchJSON(_ address: String) async -> SdgaEgress? {
    guard let url = URL(string: address), let data = await request(url) else { return nil }
    guard let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
      let ip = root["ip"] as? String, !ip.isEmpty
    else { return nil }
    let rawCountry = (root["country_code"] as? String)?.uppercased()
    let country = rawCountry?.count == 2 ? rawCountry : nil
    let connection = root["connection"] as? [String: Any]
    let isp = [connection?["isp"] as? String, root["organization"] as? String, root["isp"] as? String]
      .compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines) }
      .first { !$0.isEmpty }
    return SdgaEgress(address: ip, countryCode: country, isp: isp)
  }

  private static func fetchTrace() async -> SdgaEgress? {
    guard let url = URL(string: "https://www.cloudflare.com/cdn-cgi/trace"),
      let data = await request(url),
      let text = String(data: data, encoding: .utf8)
    else { return nil }
    var fields: [String: String] = [:]
    for line in text.split(separator: "\n") {
      let parts = line.split(separator: "=", maxSplits: 1)
      if parts.count == 2 {
        fields[String(parts[0]).trimmingCharacters(in: .whitespaces)] =
          String(parts[1]).trimmingCharacters(in: .whitespaces)
      }
    }
    guard let ip = fields["ip"], !ip.isEmpty else { return nil }
    let rawCountry = fields["loc"]?.uppercased()
    let country = rawCountry?.count == 2 ? rawCountry : nil
    return SdgaEgress(address: ip, countryCode: country, isp: nil)
  }

  private static func request(_ url: URL) async -> Data? {
    var request = URLRequest(url: url)
    request.timeoutInterval = 8
    request.setValue("application/json, text/plain", forHTTPHeaderField: "Accept")
    request.setValue("rhymes-ios", forHTTPHeaderField: "User-Agent")
    guard let (data, response) = try? await URLSession.shared.data(for: request),
      let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode)
    else { return nil }
    return data
  }
}
