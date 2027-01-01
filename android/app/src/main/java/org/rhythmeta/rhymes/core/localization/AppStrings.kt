package org.rhythmeta.rhymes.core.localization

import android.app.Application
import android.content.res.Resources
import androidx.annotation.StringRes
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R

// Also used by notification services, bitmap renderers and non-composable callbacks.
// Keep the application's Resources, never a translated string or activity context.
private lateinit var appResources: Resources

internal fun installAppStrings(application: Application) {
    appResources = application.resources
    SharedMessage.localize = { message, args -> appString(message.resource, *args) }
}

internal fun appString(@StringRes id: Int, vararg args: Any?): String =
    if (args.isEmpty()) appResources.getString(id) else appResources.getString(id, *args)

// Keep persisted filter keys, score markers and chart identifiers locale-independent.
internal fun gameLabel(value: String): String = when (value) {
    "无" -> appString(R.string.text_none)
    "标准" -> appString(R.string.text_standard)
    "彩 FC" -> appString(R.string.text_rainbow_fc)
    "铂 FC" -> appString(R.string.text_platinum_fc)
    "金 FC" -> appString(R.string.text_gold_fc)
    "S+ 及以下" -> appString(R.string.text_s_or_lower)
    "其他" -> appString(R.string.text_other)
    "极" -> appString(R.string.text_plate_kiwami)
    "将" -> appString(R.string.text_plate_sho)
    else -> value
}

internal val PlateGoal.localizedRequirement: String
    get() = if (requirement.endsWith(" 或以上")) appString(R.string.text_or_better, gameLabel(requirement.substringBefore(" 或以上"))) else requirement

private val SharedMessage.resource: Int
    get() = when (this) {
        SharedMessage.Collections -> R.string.text_collections
        SharedMessage.Charts -> R.string.text_charts
        SharedMessage.SubmissionFailedTryAgainLater -> R.string.text_submission_failed_try_again_later
        SharedMessage.NetImportFailedCheckYourConnectionAnd -> R.string.text_net_import_failed_check_your_connection_and
        SharedMessage.SubmittedForCommunityVoting -> R.string.text_submitted_for_community_voting
        SharedMessage.DailySubmissionLimitReachedTryTomorrow -> R.string.text_daily_submission_limit_reached_try_tomorrow
        SharedMessage.SignInToRhythmetaFirst -> R.string.text_sign_in_to_rhythmeta_first
        SharedMessage.EnterAValidAliasOf164 -> R.string.text_enter_a_valid_alias_of_1_64
        SharedMessage.ThisAliasIsAlreadyInTheLibrary -> R.string.text_this_alias_is_already_in_the_library
        SharedMessage.AModeratorRejectedThisAliasItCannot -> R.string.text_a_moderator_rejected_this_alias_it_cannot
        SharedMessage.ThisAliasOrSubmissionAlreadyExists -> R.string.text_this_alias_or_submission_already_exists
        SharedMessage.CannotParseBackupProtobuf -> R.string.text_cannot_parse_backup_protobuf
        SharedMessage.IncorrectBackupIdentifierOrVersion -> R.string.text_incorrect_backup_identifier_or_version
        SharedMessage.BackupMustContainExactlyOneActiveProfile -> R.string.text_backup_must_contain_exactly_one_active_profile
        SharedMessage.EntryInvalidOrDuplicateId -> R.string.text_entry_invalid_or_duplicate_id
        SharedMessage.Profile -> R.string.text_profile
        SharedMessage.ProfileDetail -> R.string.text_profile_detail
        SharedMessage.InvalidName -> R.string.text_invalid_name
        SharedMessage.AvatarExceeds16Mib -> R.string.text_avatar_exceeds_16_mib
        SharedMessage.UnsupportedServer -> R.string.text_unsupported_server
        SharedMessage.PlayHistoryDetail -> R.string.text_play_history_detail
        SharedMessage.CollectionItem -> R.string.text_collection_item
        SharedMessage.CollectionItemHasNoCollectionOrSong -> R.string.text_collection_item_has_no_collection_or_song
        SharedMessage.ProfileNotFound -> R.string.text_profile_not_found
        SharedMessage.InvalidChartKey -> R.string.text_invalid_chart_key
        SharedMessage.ScoreOutOfRange -> R.string.text_score_out_of_range
        SharedMessage.InvalidChartConstant -> R.string.text_invalid_chart_constant
        SharedMessage.BestScore -> R.string.text_best_score
        SharedMessage.PlayDetail -> R.string.text_play_detail
        SharedMessage.InvalidBackupSize -> R.string.text_invalid_backup_size
        SharedMessage.CannotDecompressBackupCheckFileIntegrity -> R.string.text_cannot_decompress_backup_check_file_integrity
        SharedMessage.UnpackedSizeDiffersFromTheCloudRecord -> R.string.text_unpacked_size_differs_from_the_cloud_record
        SharedMessage.ProfileCountDiffersFromTheCloudRecord -> R.string.text_profile_count_differs_from_the_cloud_record
        SharedMessage.InvalidRhymesBackupHeader -> R.string.text_invalid_rhymes_backup_header
        SharedMessage.InvalidRhymesBackupPartitionSize -> R.string.text_invalid_rhymes_backup_partition_size
        SharedMessage.BackupExceedsThe16MibUncompressedLimit -> R.string.text_backup_exceeds_the_16_mib_uncompressed_limit
        SharedMessage.CannotIdentifySongFromChartKeyUpdate -> R.string.text_cannot_identify_song_from_chart_key_update
        SharedMessage.MissingDifficulty -> R.string.text_missing_difficulty
        SharedMessage.CannotReadLocalLibraryDownloadAgain -> R.string.text_cannot_read_local_library_download_again
        SharedMessage.CheckFailedHttp -> R.string.text_check_failed_http
        SharedMessage.CannotSaveLibraryCheckAvailableStorage -> R.string.text_cannot_save_library_check_available_storage
        SharedMessage.VerificationFailedDownloadAgain -> R.string.text_verification_failed_download_again
        SharedMessage.RequestFailedCheckConnectionAndStorageThen -> R.string.text_request_failed_check_connection_and_storage_then
        SharedMessage.DownloadFailedHttp -> R.string.text_download_failed_http
        SharedMessage.Mode -> R.string.text_mode
        SharedMessage.RequestFailed -> R.string.text_request_failed
        SharedMessage.AliasSyncIncompleteTryAgain -> R.string.text_alias_sync_incomplete_try_again
        SharedMessage.UnsupportedBackupVersion -> R.string.text_unsupported_backup_version
        SharedMessage.BackupIsEmptyOrExceeds64Mib -> R.string.text_backup_is_empty_or_exceeds_64_mib
        SharedMessage.InvalidBackupDownloadUrl -> R.string.text_invalid_backup_download_url
        SharedMessage.DownloadExceedsTheRecordedBackupSize -> R.string.text_download_exceeds_the_recorded_backup_size
        SharedMessage.IncompleteBackupDownloadAgain -> R.string.text_incomplete_backup_download_again
        SharedMessage.Sha256MismatchDownloadAgain -> R.string.text_sha_256_mismatch_download_again
        SharedMessage.NetSessionExpiredAuthorizeAgain -> R.string.text_net_session_expired_authorize_again
        SharedMessage.InvalidAuthorizationLinkGetANewOne -> R.string.text_invalid_authorization_link_get_a_new_one
        SharedMessage.UnexpectedNetResponseFormatTryLater -> R.string.text_unexpected_net_response_format_try_later
        SharedMessage.DownloadSongDataFirstDetail -> R.string.text_download_song_data_first_detail
        SharedMessage.ProfileChangedImportAgain -> R.string.text_profile_changed_import_again
        SharedMessage.SelectAChunithmChinaProfile -> R.string.text_select_a_chunithm_china_profile
        SharedMessage.CannotSaveScoresCheckTheTargetProfileDetail -> R.string.text_cannot_save_scores_check_the_target_profile_detail
        SharedMessage.CannotConnectToNetCheckYourConnection -> R.string.text_cannot_connect_to_net_check_your_connection
        SharedMessage.MissingBpmInSimaiFile -> R.string.text_missing_bpm_in_simai_file
        SharedMessage.IncompleteOrDamagedShareCode -> R.string.text_incomplete_or_damaged_share_code
        SharedMessage.CollectionIsTooLarge -> R.string.text_collection_is_too_large
        SharedMessage.UnexpectedExtraDataInShareCode -> R.string.text_unexpected_extra_data_in_share_code
        SharedMessage.UnknownVersion -> R.string.text_unknown_version
        SharedMessage.AttackOrWorse -> R.string.text_attack_or_worse
        SharedMessage.JusticeOrWorse -> R.string.text_justice_or_worse
        SharedMessage.ExceptJustice -> R.string.text_except_justice
        SharedMessage.BetweenSongs -> R.string.text_between_songs
        SharedMessage.Every1000Combos -> R.string.text_every_1_000_combos
        SharedMessage.AttackOrBetter -> R.string.text_attack_or_better
        SharedMessage.Random -> R.string.text_random
        SharedMessage.RandomPool -> R.string.text_random_pool
        SharedMessage.Estimated -> R.string.text_estimated
        SharedMessage.Provisional -> R.string.text_provisional
    }
