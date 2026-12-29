import Foundation
import Shared

nonisolated struct ScoreImportError: Error {
    let code: String

    var message: String {
        let key = switch code {
        case "sgwcmaid_not_configured": "notConfigured"
        case "chime_keychip_missing": "keychipMissing"
        case "invalid_sgwcmaid": "invalidCode"
        case "chime_code_invalid_or_expired": "codeInvalid"
        case "chime_code_already_used": "codeUsed"
        case "sgwcmaid_binding_invalid": "bindingInvalid"
        case "game_account_already_logged_in", "game_login_100": "sessionBusy"
        case "chime_empty_credentials": "credentials"
        case "chime_network": "network"
        case "chime_timeout": "timeout"
        case "binding_save": "bindingSave"
        default: code.hasPrefix("game_login_") ? "login" : "service"
        }
        return cabinetText("error." + key)
    }
}

nonisolated func cabinetText(_ key: String) -> String {
    Bundle.main.localizedString(forKey: key, value: nil, table: "SGWCMAID")
}

nonisolated struct SgwcmaidConfig: Decodable, Sendable {
    let chimeUrl, gameServer, aesKey, aesIv, apiSalt, chimeSecret, titleKey: String
    let keychip: String?
    let placeId, regionId: Int?
    var chimeURL: String { chimeUrl }
    var aesIV: String { aesIv }
    var isComplete: Bool {
        !chimeUrl.isEmpty && !gameServer.isEmpty && aesKey.count == 32 && aesIv.count == 16
            && !apiSalt.isEmpty && !chimeSecret.isEmpty && !titleKey.isEmpty
    }

    static let current: Self? = {
        guard let url = Bundle.main.url(forResource: "sgwcmaid", withExtension: "json"),
              let data = try? Data(contentsOf: url) else { return nil }
        return try? JSONDecoder().decode(Self.self, from: data)
    }()
}

enum SgwcmaidService {
    struct Binding: Codable {
        let userId: Int
        let name: String
    }

    static func binding(_ id: String) throws -> Binding? {
        guard let json = try RhythmetaKeychain().read(key: "sgwcmaid.binding.\(id)").value else { return nil }
        return try JSONDecoder().decode(Binding.self, from: Data(json.utf8))
    }

    static func unbind(_ id: String) throws {
        try RhythmetaKeychain().write(key: "sgwcmaid.binding.\(id)", value: nil)
    }

    static func fetch(_ player: Profile, code: String?) async throws -> String {
        guard player.game == .maimai, player.server == .cn,
              let config = SgwcmaidConfig.current, config.isComplete else {
            throw ScoreImportError(code: "sgwcmaid_not_configured")
        }
        let music: SgwcmaidFetchedMusic
        if let code {
            music = try await fetchMusicUsingKeychips(code: code, config: config)
        } else {
            guard let bound = try binding(player.id) else { throw ScoreImportError(code: "sgwcmaid_binding_invalid") }
            music = try await ChimeGetUserDataClient(config: config).fetchOwnMusic(userID: bound.userId)
        }
        guard music.userID > 0 else { throw ScoreImportError(code: "sgwcmaid_binding_invalid") }
        let data = try JSONEncoder().encode(Binding(userId: music.userID, name: music.playerName))
        do {
            try RhythmetaKeychain().write(key: "sgwcmaid.binding.\(player.id)", value: String(decoding: data, as: UTF8.self))
        } catch { throw ScoreImportError(code: "binding_save") }
        return String(decoding: music.data, as: UTF8.self)
    }

    private static func fetchMusicUsingKeychips(code: String, config: SgwcmaidConfig) async throws
        -> SgwcmaidFetchedMusic {
        let store = SgwcmaidKeychipStore.shared
        let plan = SgwcmaidKeychipSelector.plan(
            catalog: .bundled, provinceID: store.selectedProvinceID, cursor: store.cursor)
        let candidates = plan.attempts()
        let client = ChimeGetUserDataClient(config: config)
        var lastError: ScoreImportError?
        var attempted = 0

        for keychip in candidates {
            try Task.checkCancellation()
            attempted += 1
            let cabinet = SgwcmaidCabinet(keychip: keychip)
            let session: SgwcmaidChimeSession
            do {
                session = try await client.resolveSession(code: code, cabinet: cabinet)
            } catch let error as ScoreImportError {
                guard SgwcmaidKeychipFailure.isRetryable(error.code) else { throw error }
                lastError = error
                continue
            }
            // The code is consumed from here on. Move the cursor before the game
            // fetch so a retried import starts with the next cabinet, and never
            // replay the fetch on another cabinet.
            store.advanceCursor(by: attempted)
            return try await client.fetchMusic(session: session, cabinet: cabinet)
        }

        if let key = config.keychip, !key.isEmpty, let place = config.placeId, place > 0,
           let region = config.regionId, region > 0, !candidates.contains(where: { $0.keychip == key }) {
            let legacy = SgwcmaidCabinet(keychip: key, placeID: place, regionID: region)
            let session = try await client.resolveSession(code: code, cabinet: legacy)
            store.advanceCursor(by: attempted + 1)
            return try await client.fetchMusic(session: session, cabinet: legacy)
        }

        throw lastError ?? ScoreImportError(code: "chime_keychip_missing")
    }
}
