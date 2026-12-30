import SwiftUI

struct LicensePage: View {
    var body: some View {
        List {
            Section {
                VStack(alignment: .leading, spacing: 4) {
                    Text("rhymes").font(.headline)
                    Text("GPL-3.0-only AND LicenseRef-GPLNC-1.0")
                        .font(.footnote.monospaced()).foregroundStyle(.secondary)
                }
                document(L10n.text("中文译本"), file: "ProjectLicense-zh", icon: "character.book.closed.fill")
                document(L10n.text("英文原文"), file: "ProjectLicense", icon: "doc.text.fill")
            } header: {
                Text("项目许可")
            } footer: {
                Text("中文译本仅供参考，以英文原文为准。")
            }
            Section("第三方库与字体") {
                document(L10n.text("Kotlin、kotlinx、Ktor 和 Okio"), file: "ApacheLicense", note: "Apache-2.0")
                document("Swift-WebP", file: "SwiftWebPLicense", note: "MIT")
                document("libwebp", file: "WebPLicense", note: "BSD-3-Clause")
                document("stb_vorbis", file: "VorbisLicense", note: "MIT / Public Domain")
                document(L10n.text("Sora 字体"), file: "Sora-OFL", note: "SIL OFL 1.1", icon: "textformat")
                document(L10n.text("谱面预览素材"), file: "NOTICE", icon: "music.note")
            }
        }
        .navigationTitle("开源许可")
        .navigationBarTitleDisplayMode(.large)
    }

    private func document(_ name: String, file: String, note: String? = nil, icon: String = "doc.plaintext") -> some View {
        NavigationLink {
            LicenseTextPage(name: name, file: file)
        } label: {
            Label {
                VStack(alignment: .leading, spacing: 3) {
                    Text(name)
                    if let note { Text(note).font(.footnote).foregroundStyle(.secondary) }
                }
            } icon: {
                Image(systemName: icon)
            }
        }
    }
}
