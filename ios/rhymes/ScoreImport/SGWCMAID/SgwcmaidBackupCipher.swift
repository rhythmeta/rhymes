import CryptoKit
import Foundation
import Shared

// maimaid snapshot v1: version byte followed by CryptoKit's nonce, ciphertext and tag.
nonisolated final class SgwcmaidBackupCipher: CabinetCipher {
    private func key(_ account: String) -> SymmetricKey {
        HKDF<SHA256>.deriveKey(inputKeyMaterial: SymmetricKey(data: Data(account.utf8)),
                               salt: Data("maimaid.backup.sgwcmaid.v1".utf8),
                               info: Data("aes-256-gcm".utf8), outputByteCount: 32)
    }

    func seal(json: String, account: String) throws -> KotlinByteArray {
        let box = try AES.GCM.seal(Data(json.utf8), using: key(account))
        guard let bytes = box.combined else { throw CocoaError(.fileWriteUnknown) }
        let result = KotlinByteArray(size: Int32(bytes.count + 1))
        result.set(index: 0, value: 1)
        for (index, byte) in bytes.enumerated() { result.set(index: Int32(index + 1), value: Int8(bitPattern: byte)) }
        return result
    }

    func open(blob: KotlinByteArray, account: String) -> String? {
        guard blob.size > 29, blob.get(index: 0) == 1 else { return nil }
        let bytes = Data((1..<blob.size).map { UInt8(bitPattern: blob.get(index: $0)) })
        guard let box = try? AES.GCM.SealedBox(combined: bytes),
              let plain = try? AES.GCM.open(box, using: key(account)) else { return nil }
        return String(data: plain, encoding: .utf8)
    }
}
