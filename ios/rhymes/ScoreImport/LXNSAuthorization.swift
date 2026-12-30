import SwiftUI

struct LXNSAuthorization: View {
    @FocusState.Binding var editing: Bool
    let authorize: () -> Void
    let submit: (String) -> Void
    @State private var code = ""

    var body: some View {
        Section {
            ImportActionRow(title: L10n.text("在浏览器中打开授权页面"), symbol: "safari.fill", tint: .indigo, opensBrowser: true) {
                editing = false
                code = ""
                authorize()
            }
        } header: { Text("第一步：获取授权码") } footer: {
            Text("登录落雪咖啡屋并授权，复制页面上的授权码。")
        }
        Section {
            VStack(spacing: 14) {
                HStack(spacing: 12) {
                    ImportIcon(symbol: "key.fill", tint: .gray)
                    TextField(L10n.text("粘贴浏览器中的授权码"), text: $code)
                        .focused($editing).textInputAutocapitalization(.never).autocorrectionDisabled()
                        .submitLabel(.done).privacySensitive()
                    if !code.isEmpty {
                        Button("清除", systemImage: "xmark.circle.fill") { code = "" }
                            .labelStyle(.iconOnly).buttonStyle(.plain).foregroundStyle(.secondary)
                    }
                }
                Button {
                    editing = false
                    submit(code)
                    code = ""
                } label: {
                    Text("开始导入").bold().frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent).controlSize(.large)
                .disabled(code.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || code.utf16.count > 4096)
            }.padding(.vertical, 6).id("lxns-code")
        } header: { Text("第二步：输入授权码并导入") } footer: {
            Text("本机所有档案共用此授权，成绩只会导入所选档案。")
        }
    }
}
