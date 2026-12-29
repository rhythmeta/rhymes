import SwiftUI

struct BestShare: Identifiable, UIViewControllerRepresentable {
    let id = UUID()
    let url: URL

    func makeUIViewController(context: Context) -> UIActivityViewController {
        let controller = UIActivityViewController(activityItems: [url], applicationActivities: nil)
        controller.completionWithItemsHandler = { [url] _, _, _, _ in
            if url.isFileURL { try? FileManager.default.removeItem(at: url) }
        }
        return controller
    }

    func updateUIViewController(_ controller: UIActivityViewController, context: Context) {}
}
