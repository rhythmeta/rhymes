import CommonCrypto
import Foundation
import zlib

nonisolated enum AstroDxCacheError: Error, Equatable {
  case tooLarge
  case invalid
}

nonisolated enum AstroDxCacheCodec {
  static let maximumInputBytes = 16 * 1024 * 1024
  private static let maximumJSONBytes = 64 * 1024 * 1024
  private static let key = Array("94625184621352165487465213218452".utf8)

  @concurrent
  static func read(_ url: URL) async throws -> Data {
    let scoped = url.startAccessingSecurityScopedResource()
    defer { if scoped { url.stopAccessingSecurityScopedResource() } }
    let file = try FileHandle(forReadingFrom: url)
    defer { try? file.close() }
    guard let data = try file.read(upToCount: maximumInputBytes + 1), !data.isEmpty else {
      throw AstroDxCacheError.invalid
    }
    guard data.count <= maximumInputBytes else { throw AstroDxCacheError.tooLarge }
    return data
  }

  @concurrent
  static func decode(_ input: Data) async throws -> String {
    guard !input.isEmpty, input.count <= maximumInputBytes else { throw AstroDxCacheError.tooLarge }
    let text = (String(data: input, encoding: .utf8) ?? "").trimmingCharacters(in: CharacterSet.whitespacesAndNewlines.union(CharacterSet(charactersIn: "\u{FEFF}")))
    let json: Data
    if text.hasPrefix("{") {
      json = Data(text.utf8)
    } else if input.starts(with: [0x1f, 0x8b]) {
      json = try inflate(input, windowBits: 15 + 16)
    } else if !text.isEmpty, text.unicodeScalars.allSatisfy({
      CharacterSet(charactersIn: "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/=\r\n\t ")
        .contains($0)
    }), let encrypted = Data(base64Encoded: text.filter { !$0.isWhitespace }) {
      json = try decrypt(encrypted)
    } else {
      let hasZlibHeader = input.count >= 2
        && (input[input.startIndex] & 0x0F) == 8
        && ((Int(input[input.startIndex]) * 256 + Int(input[input.index(after: input.startIndex)])) % 31 == 0)
      json = try inflate(input, windowBits: hasZlibHeader ? 15 : -15)
    }

    guard let text = String(data: json, encoding: .utf8) else { throw AstroDxCacheError.invalid }
    return text
  }

  private static func decrypt(_ input: Data) throws -> Data {
    guard !input.isEmpty, input.count.isMultiple(of: kCCBlockSizeAES128) else {
      throw AstroDxCacheError.invalid
    }
    var output = [UInt8](repeating: 0, count: input.count + kCCBlockSizeAES128)
    var outputCount = 0
    let status = input.withUnsafeBytes { source in
      CCCrypt(
        CCOperation(kCCDecrypt), CCAlgorithm(kCCAlgorithmAES),
        CCOptions(kCCOptionPKCS7Padding | kCCOptionECBMode), key, key.count, nil,
        source.baseAddress, input.count, &output, output.count, &outputCount
      )
    }
    guard status == kCCSuccess else { throw AstroDxCacheError.invalid }
    return Data(output.prefix(outputCount))
  }

  private static func inflate(_ input: Data, windowBits: Int32) throws -> Data {
    var stream = z_stream()
    guard inflateInit2_(&stream, windowBits, ZLIB_VERSION, Int32(MemoryLayout<z_stream>.size)) == Z_OK else {
      throw AstroDxCacheError.invalid
    }
    defer { inflateEnd(&stream) }
    return try input.withUnsafeBytes { source in
      stream.next_in = UnsafeMutablePointer(mutating: source.bindMemory(to: Bytef.self).baseAddress)
      stream.avail_in = uInt(source.count)
      var output = Data()
      while true {
        try Task.checkCancellation()
        var buffer = [UInt8](repeating: 0, count: 64 * 1024)
        let status = buffer.withUnsafeMutableBytes { target in
          stream.next_out = target.bindMemory(to: Bytef.self).baseAddress
          stream.avail_out = uInt(target.count)
          return zlib.inflate(&stream, Z_NO_FLUSH)
        }
        output.append(contentsOf: buffer.prefix(buffer.count - Int(stream.avail_out)))
        guard output.count <= maximumJSONBytes else { throw AstroDxCacheError.tooLarge }
        if status == Z_STREAM_END {
          guard stream.avail_in == 0 else { throw AstroDxCacheError.invalid }
          return output
        }
        guard status == Z_OK, stream.avail_in > 0 || stream.avail_out == 0 else {
          throw AstroDxCacheError.invalid
        }
      }
    }
  }
}
