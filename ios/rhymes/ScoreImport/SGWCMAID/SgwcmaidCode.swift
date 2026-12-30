import Foundation

/// Format rules for the QR payload printed on a China-server cabinet.
///
/// A payload is the literal `SGWCMAID` prefix followed by a header and the
/// per-cabinet code. Only the characters after the 20th are forwarded to the
/// chime service, mirroring the Android implementation.
nonisolated enum SgwcmaidCode {
  static let prefix = "SGWCMAID"
  static let headerLength = 20

  static func isRecognized(_ value: String) -> Bool {
    value.hasPrefix(prefix) && value.count > headerLength
  }

  static func payload(of value: String) -> String? {
    guard isRecognized(value) else { return nil }
    return String(value.dropFirst(headerLength))
  }
}

extension SgwcmaidCode {
    nonisolated static func extract(_ input: String) -> String? {
        let raw = input.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !raw.isEmpty, raw.count <= 8192 else { return nil }
        var code = raw
        if !raw.hasPrefix(prefix) {
            guard let url = URL(string: raw), let host = url.host?.lowercased() else { return nil }
            let parts = url.path.lowercased().split(separator: "/")
            guard let last = parts.last else { return nil }
            switch url.scheme?.lowercased() {
            case "https", "http":
                guard host == "wq.wahlap.net", parts.count == 3, parts[0] == "qrcode",
                      parts[1] == "req", last.hasSuffix(".html") else { return nil }
            case "rhymes", "maimaid":
                guard host == "sgwcmaid" else { return nil }
            default: return nil
            }
            code = last.dropLast(last.hasSuffix(".html") ? 5 : 0).uppercased()
            if code.hasPrefix("MAID") { code = "SGWC" + code }
        }
        guard isRecognized(code), code.allSatisfy({ $0.isASCII && ($0.isLetter || $0.isNumber) }) else { return nil }
        return code
    }
}
