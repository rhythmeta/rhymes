package org.rhythmeta.rhymes

import kotlinx.serialization.Serializable

const val AliasPageSize = 100

@Serializable
internal data class AliasRows(val rows: List<AliasCandidate>)

@Serializable
data class AliasCandidate(
    val candidateId: String,
    val songIdentifier: String,
    val aliasText: String,
    val status: String = "voting",
    val voteCloseAt: String? = null,
    val supportCount: Int = 0,
    val opposeCount: Int = 0,
    val myVote: Int? = null,
)

@Serializable
data class AliasVote(
    val candidateId: String,
    val supportCount: Int,
    val opposeCount: Int,
    val myVote: Int? = null,
)

const val CommunityAliasDailyQuota = 5
const val CommunityAliasMaxLength = 64

@Serializable
data class CommunitySubmitResult(
    val status: String = "error",
    val duplicateReason: String? = null,
    val similarAliases: List<String> = emptyList(),
    val quotaRemaining: Int? = null,
) {
    val displayMessage: String get() = when (status) {
        "created" -> "投稿成功，已进入社区投票"
        "quota_exceeded" -> "今日投稿次数已用完，请明天再试。"
        "unauthenticated" -> "请先登录 Rhythmeta 账户。"
        "invalid_request" -> "请输入 1–64 个字符的有效别名。"
        "rejected_duplicate" -> when (duplicateReason) {
            "lxns_existing" -> "曲库中已存在这个别名。"
            "admin_rejected_locked" -> "这个别名已被管理员驳回，暂时不能再次投稿。"
            else -> "社区中已存在这个别名或相同投稿。"
        }
        else -> "投稿失败，请稍后重试。"
    }
}
