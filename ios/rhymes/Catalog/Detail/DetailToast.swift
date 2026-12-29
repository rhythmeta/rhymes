import SwiftUI

@MainActor
@Observable
final class DetailToast {
    private(set) var message: String?
    private(set) var presentation = 0

    func show(_ text: String) {
        presentation += 1
        message = text
    }

    func dismiss() {
        message = nil
    }
}
