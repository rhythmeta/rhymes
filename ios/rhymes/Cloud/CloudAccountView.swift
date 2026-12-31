import AuthenticationServices
import Shared
import SwiftUI

struct CloudAccountView: View {
    @Environment(AppStore.self) private var store
    @Environment(\.webAuthenticationSession) private var session
    @State private var confirmLogout = false
    private var cloud: CloudAccount { store.cloud }

    var body: some View {
        List {
            Section {
                CloudAccountSummary(user: cloud.user)
                    .listRowInsets(EdgeInsets(top: 8, leading: 0, bottom: 8, trailing: 0))
                    .listRowBackground(Color.clear)
            } footer: {
                Text("账户信息用于启用云端同步，令牌会加密存储在本机。")
            }
            .listSectionSeparator(.hidden)
            if let user = cloud.user {
                Section {
                    action("备份到云端", "icloud.and.arrow.up.fill", .blue, operation: .backup) { await cloud.backup(store) }
                        .disabled(store.library?.profiles.isEmpty != false)
                    action("刷新备份列表", "arrow.clockwise", .green, operation: .refresh) { await cloud.refresh(store) }
                } header: {
                    Text("数据同步")
                } footer: {
                    Text("手动备份档案、成绩、收藏与偏好设置，保留最近三份。持有下载链接的人可读取备份，请勿分享。")
                }
                CloudSnapshots().id(user.id)
                Section {
                    Button(role: .destructive) { confirmLogout = true } label: {
                        HStack {
                            Text("退出登录")
                            Spacer()
                            DelayedFeedback(active: cloud.operation == .logout) { visible in
                                if visible { ProgressView().controlSize(.small) }
                            }
                        }
                    }
                    .disabled(cloud.busy)
                    .confirmationDialog("退出登录", isPresented: $confirmLogout, titleVisibility: .visible) {
                        Button("退出登录", role: .destructive) { Task { await cloud.logout() } }
                        Button("取消", role: .cancel) {}
                    } message: { Text("确定退出当前账号吗？本机档案和成绩会保留。") }
                }
            } else {
                Section {
                    login(L10n.text("登录"), "person.crop.circle.badge.checkmark", .blue, "login")
                    login(L10n.text("注册"), "person.badge.plus.fill", .green, "register")
                }
            }
        }
        .navigationTitle("云端账户")
        .navigationBarTitleDisplayMode(.large)
        .overlay(alignment: .bottom) {
            if let message = cloud.notice {
                CloudAccountNotice(message: message, isError: cloud.isError).padding(20)
            }
        }
        .task(id: cloud.notice) {
            guard cloud.notice != nil else { return }
            do { try await Task.sleep(for: .seconds(4)) } catch { return }
            cloud.notice = nil
        }
        .task { await cloud.refresh(store, initial: true) }
    }

    private func login(_ title: String, _ icon: String, _ color: Color, _ mode: String) -> some View {
        action(title, icon, color) { await cloud.authenticate(mode, session: session, store: store) }
    }

    private func action(_ title: String, _ icon: String, _ color: Color,
                        operation: CloudAccount.Operation? = nil, perform: @escaping @MainActor () async -> Void) -> some View {
        Button { Task { await perform() } } label: {
            DelayedFeedback(active: operation != nil && cloud.operation == operation) { visible in
                HStack {
                    SettingsRowLabel(title: title, icon: icon, color: color, rotating: visible && operation == .refresh)
                    Spacer()
                    Group {
                        if visible && operation == .backup {
                            ProgressView().controlSize(.small).accessibilityLabel("正在备份")
                        } else {
                            Image(systemName: "chevron.right").font(.footnote.bold()).foregroundStyle(.tertiary)
                        }
                    }.frame(width: 18, height: 18)
                }.contentShape(.rect)
            }
        }
        .buttonStyle(.plain)
        .disabled(cloud.busy && cloud.operation != operation)
    }
}
