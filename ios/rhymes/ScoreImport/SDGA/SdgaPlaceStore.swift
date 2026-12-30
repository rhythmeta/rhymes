import Foundation

/// Persists the manually selected import region/arcade and the load-balancing
/// cursor. The selection is local-only and never derived from device location.
@MainActor
final class SdgaPlaceStore {
  static let shared = SdgaPlaceStore()

  private let defaults: UserDefaults
  private enum Keys {
    static let country = "sdga.import.country"
    static let place = "sdga.import.place"
    static let cursor = "sdga.import.cursor"
  }

  init(defaults: UserDefaults = .standard) {
    self.defaults = defaults
  }

  /// `nil` means automatic: use the whole catalog.
  var country: String? {
    get { defaults.string(forKey: Keys.country)?.nonEmpty }
    set { defaults.set(newValue?.nonEmpty, forKey: Keys.country) }
  }

  /// `nil` means every arcade of the selected country.
  var placeID: Int? {
    get {
      let value = defaults.integer(forKey: Keys.place)
      return value > 0 ? value : nil
    }
    set { defaults.set(newValue ?? 0, forKey: Keys.place) }
  }

  var cursor: Int { defaults.integer(forKey: Keys.cursor) }

  /// Rotates the pool so consecutive imports spread across cabinets.
  func advanceCursor(by count: Int) {
    let next = (cursor + max(0, count)) % 1_000_000
    defaults.set(next, forKey: Keys.cursor)
  }
}

extension String {
  fileprivate var nonEmpty: String? { isEmpty ? nil : self }
}
