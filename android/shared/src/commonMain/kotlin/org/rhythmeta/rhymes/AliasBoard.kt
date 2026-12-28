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
        "created" -> SharedMessage.SubmittedForCommunityVoting()
        "quota_exceeded" -> SharedMessage.DailySubmissionLimitReachedTryTomorrow()
        "unauthenticated" -> SharedMessage.SignInToRhythmetaFirst()
        "invalid_request" -> SharedMessage.EnterAValidAliasOf164()
        "rejected_duplicate" -> when (duplicateReason) {
            "lxns_existing" -> SharedMessage.ThisAliasIsAlreadyInTheLibrary()
            "admin_rejected_locked" -> SharedMessage.AModeratorRejectedThisAliasItCannot()
            else -> SharedMessage.ThisAliasOrSubmissionAlreadyExists()
        }
        else -> SharedMessage.SubmissionFailedTryAgainLater()
    }
}
