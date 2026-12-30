import SwiftUI
import Shared

private struct CommunityQuotaShakeEffect: GeometryEffect {
    var amount: CGFloat = 12
    var shakesPerUnit: CGFloat = 4
    var animatableData: CGFloat

    func effectValue(size: CGSize) -> ProjectionTransform {
        ProjectionTransform(
            CGAffineTransform(
                translationX: amount * sin(animatableData * .pi * shakesPerUnit),
                y: 0
            )
        )
    }
}

struct SongAliasSection: View {
    let song: DetailSong
    @Environment(AppStore.self) private var store
    @Environment(DetailToast.self) private var toast
    @State private var communityAliasDraft = ""
    @State private var communityQuotaShakePhase: CGFloat = 0
    @State private var isCommunityQuotaBarFlashing = false
    private let communityAliasDailyQuotaLimit = 5
    private var communityAliasDailyUsedCount: Int { min(communityAliasDailyQuotaLimit, song.community.used ?? 0) }
    private var isSubmittingCommunityAlias: Bool { song.community.submitting }
    private var myCommunityCandidates: [AliasCandidate] { song.community.candidates }

    private func submitCommunityAlias() async {
        guard communityAliasDailyUsedCount < communityAliasDailyQuotaLimit else {
            triggerCommunityQuotaLimitFeedback()
            return
        }
        if await song.community.submit(communityAliasDraft, song: song, cloud: store.cloud) {
            communityAliasDraft = ""
            toast.show(String(localized: "community.alias.submit.success"))
        } else if communityAliasDailyUsedCount >= communityAliasDailyQuotaLimit {
            triggerCommunityQuotaLimitFeedback()
        } else {
            toast.show(song.community.error ?? song.community.message ?? L10n.text("投稿失败"))
        }
    }

    private var communityAliasDailyUsageProgress: Double {
        guard communityAliasDailyQuotaLimit > 0 else { return 0 }
        return min(max(Double(communityAliasDailyUsedCount) / Double(communityAliasDailyQuotaLimit), 0), 1)
    }

    private var communityAliasDailyUsageColor: Color {
        // Hue 0.33 ~= green, 0.00 = red.
        let hue = 0.33 * (1 - communityAliasDailyUsageProgress)
        return Color(hue: hue, saturation: 0.82, brightness: 0.92)
    }

    private func triggerCommunityQuotaLimitFeedback() {
        UINotificationFeedbackGenerator().notificationOccurred(.warning)

        withAnimation(.linear(duration: 0.42)) {
            communityQuotaShakePhase += 1
        }

        Task { @MainActor in
            await flashCommunityQuotaBar()
        }
    }

    @MainActor
    private func flashCommunityQuotaBar() async {
        for _ in 0..<3 {
            withAnimation(.easeInOut(duration: 0.1)) {
                isCommunityQuotaBarFlashing = true
            }
            try? await Task.sleep(for: .milliseconds(110))
            withAnimation(.easeInOut(duration: 0.1)) {
                isCommunityQuotaBarFlashing = false
            }
            try? await Task.sleep(for: .milliseconds(110))
        }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Label("community.alias.section.title", systemImage: "person.3.sequence.fill")
                    .font(.system(size: 14, weight: .semibold))

                Spacer()

                NavigationLink(destination: CommunityAliasPage(player: song.context.profile, fromDetail: true)) {
                    Text("community.alias.section.board")
                        .font(.system(size: 12, weight: .semibold))
                }
                .buttonStyle(.plain)
            }

            if store.cloud.user != nil {
                VStack(alignment: .leading, spacing: 8) {
                    HStack(spacing: 8) {
                        let usedCount = communityAliasDailyUsedCount
                        let quotaLimit = communityAliasDailyQuotaLimit
                        Text(
                            String(
                                localized: "community.alias.section.dailyQuota \(usedCount) \(quotaLimit)"
                            )
                        )
                            .font(.system(size: 11, weight: .semibold))
                            .foregroundStyle(.secondary)
                        Spacer()
                    }

                    GeometryReader { proxy in
                        ZStack(alignment: .leading) {
                            Capsule()
                                .fill(Color.secondary.opacity(0.18))

                            Capsule()
                                .fill(communityAliasDailyUsageColor)
                                .frame(
                                    width: max(
                                        0,
                                        proxy.size.width * communityAliasDailyUsageProgress
                                    )
                                )
                                .overlay {
                                    if isCommunityQuotaBarFlashing {
                                        Capsule()
                                            .fill(.white.opacity(0.55))
                                    }
                                }
                        }
                    }
                    .frame(height: 8)
                    .opacity(isCommunityQuotaBarFlashing ? 0.45 : 1)
                    .animation(.easeInOut(duration: 0.22), value: communityAliasDailyUsedCount)
                }

                let canSubmit = !communityAliasDraft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                    && !isSubmittingCommunityAlias
                HStack(spacing: 8) {
                    TextField(
                        String(localized: "community.alias.section.submit.placeholder"), text: $communityAliasDraft
                    )
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .font(.system(size: 13))
                        .padding(.horizontal, 12)
                        .padding(.vertical, 9)
                        .background(Color.secondary.opacity(0.08), in: RoundedRectangle(cornerRadius: 10))

                    Button {
                        Task {
                            await submitCommunityAlias()
                        }
                    } label: {
                        if isSubmittingCommunityAlias {
                            ProgressView()
                                .controlSize(.small)
                        } else {
                            Text("community.alias.section.submit.action")
                                .font(.system(size: 12, weight: .bold))
                        }
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(.indigo)
                    .foregroundStyle(.white)
                    .disabled(!canSubmit)
                }
            } else {
                Text("community.alias.section.loginHint")
                    .font(.system(size: 12))
                    .foregroundStyle(.secondary)
            }

            if !myCommunityCandidates.isEmpty {
                VStack(alignment: .leading, spacing: 6) {
                    Text("community.alias.section.mySubmissions")
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(.secondary)

                    ForEach(myCommunityCandidates.prefix(4), id: \.candidateId) { item in
                        HStack(spacing: 8) {
                            Text(item.aliasText)
                                .font(.system(size: 12, weight: .medium))
                            Spacer()
                            Text(communityStatusLabel(item.status))
                                .font(.system(size: 10, weight: .bold))
                                .foregroundStyle(communityStatusColor(item.status))
                        }
                        .padding(.vertical, 2)
                    }
                }
            }
        }
        .modifier(CommunityQuotaShakeEffect(animatableData: communityQuotaShakePhase))
        .padding(.horizontal, 16)
        .padding(.vertical, 14)
        .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 14))
        .overlay(
            RoundedRectangle(cornerRadius: 14)
                .strokeBorder(Color.primary.opacity(0.06), lineWidth: 1)
        )
    }

    private func communityStatusLabel(_ status: String) -> String {
        switch status {
        case "pool_private":
            return String(localized: "community.alias.status.voting")
        case "voting":
            return String(localized: "community.alias.status.voting")
        case "approved":
            return String(localized: "community.alias.status.approved")
        case "rejected":
            return String(localized: "community.alias.status.rejected")
        default:
            return status
        }
    }

    private func communityStatusColor(_ status: String) -> Color {
        switch status {
        case "pool_private":
            return .blue
        case "voting":
            return .blue
        case "approved":
            return .green
        case "rejected":
            return .red
        default:
            return .secondary
        }
    }

}
