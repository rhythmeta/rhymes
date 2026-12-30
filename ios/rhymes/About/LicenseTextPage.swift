import SwiftUI

struct LicenseTextPage: View {
    let name: String
    let file: String
    @State private var paragraphs: [String]?

    var body: some View {
        ScrollView {
            if let paragraphs {
                LazyVStack(alignment: .leading, spacing: 14) {
                    ForEach(paragraphs.indices, id: \.self) { index in
                        Text(verbatim: paragraphs[index]).font(.subheadline)
                    }
                }.textSelection(.enabled).padding()
            } else {
                ProgressView()
            }
        }
        .navigationTitle(name)
        .navigationBarTitleDisplayMode(.large)
        .task(id: file) {
            guard let url = Bundle.main.url(forResource: file, withExtension: "txt"),
                  let text = try? String(contentsOf: url, encoding: .utf8) else {
                paragraphs = [L10n.text("无法读取许可文件")]
                return
            }
            paragraphs = text.components(separatedBy: "\n\n").filter { !$0.isEmpty }
        }
    }
}
