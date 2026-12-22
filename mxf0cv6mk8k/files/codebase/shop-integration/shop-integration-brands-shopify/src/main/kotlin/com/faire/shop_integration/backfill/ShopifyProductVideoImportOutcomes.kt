package com.faire.shop_integration.backfill

import java.util.EnumMap

internal enum class VideoImportOutcome {
    POS_PRODUCT,
    POS_LINK_IN_BATCH,
    UNMATCHED_PRODUCT,
    AMBIGUOUS_MATCH,
    INVALID_SHOPIFY_PRODUCT_ID,
    MISSING_LINK_CREDENTIALS,
    BRAND_NOT_ACTIVELY_LINKED,
    SHOPIFY_PRODUCT_BATCH_WOULD_BE_FETCHED,

    SHOPIFY_PRODUCT_BATCH_FETCHED,
    SHOPIFY_PRODUCT_BATCH_FAILED,
    SKIPPED_PRODUCT_LINK_ALREADY_UNUSABLE,
    SKIPPED_PRODUCT_AFTER_FETCH_FAILURE,
    LINK_INACTIVE,
    LINK_UNAUTHORIZED,
    LINK_SHOP_UNAVAILABLE,
    LINK_MISSING_ACCESS_SCOPE,
    SHOPIFY_PRODUCT_MISSING,

    NO_READY_HOSTED_VIDEO,
    EXTERNAL_VIDEO,
    NO_ORIGINAL_SOURCE,
    UNSUPPORTED_SOURCE_URL,
    UNSUPPORTED_FORMAT,
    UNKNOWN_OR_OVERSIZED_FILE,
    DURATION_OUT_OF_RANGE,
    INVALID_MEDIA_ID,

    VIDEO_SELECTED,
    IMPORTED_OR_EXISTING,
    ALREADY_COVERED,
    PRODUCT_NOT_ELIGIBLE,
    IMPORT_REJECTED,
    IMPORT_FAILED,
}

internal class VideoImportOutcomeCounter {
    private val counts = EnumMap<VideoImportOutcome, Int>(VideoImportOutcome::class.java)

    fun add(outcome: VideoImportOutcome, amount: Int = 1) {
        if (amount != 0) {
            counts.merge(outcome, amount, Int::plus)
        }
    }

    fun addAll(other: VideoImportOutcomeCounter) {
        for ((outcome, amount) in other.counts) {
            add(outcome, amount)
        }
    }

    fun emitMetrics(
        runType: ShopifyProductVideoImportOutcomeMetric.RunType,
        dryRun: Boolean,
        completed: Boolean,
    ) {
        for ((outcome, amount) in counts) {
            ShopifyProductVideoImportOutcomeMetric.record(outcome, amount, runType, dryRun, completed)
        }
    }

    fun toLogMetadata(): Map<String, Int> {
        return counts.entries.associate { (outcome, amount) -> "outcome.${outcome.name}" to amount }
    }
}

internal fun ShopifyProductVideoSelector.RejectionReason.toOutcome(): VideoImportOutcome {
    return when (this) {
        ShopifyProductVideoSelector.RejectionReason.NO_READY_HOSTED_VIDEO -> VideoImportOutcome.NO_READY_HOSTED_VIDEO
        ShopifyProductVideoSelector.RejectionReason.EXTERNAL_VIDEO -> VideoImportOutcome.EXTERNAL_VIDEO
        ShopifyProductVideoSelector.RejectionReason.NO_ORIGINAL_SOURCE -> VideoImportOutcome.NO_ORIGINAL_SOURCE
        ShopifyProductVideoSelector.RejectionReason.UNSUPPORTED_SOURCE_URL -> VideoImportOutcome.UNSUPPORTED_SOURCE_URL
        ShopifyProductVideoSelector.RejectionReason.UNSUPPORTED_FORMAT -> VideoImportOutcome.UNSUPPORTED_FORMAT
        ShopifyProductVideoSelector.RejectionReason.UNKNOWN_OR_OVERSIZED_FILE ->
            VideoImportOutcome.UNKNOWN_OR_OVERSIZED_FILE
        ShopifyProductVideoSelector.RejectionReason.DURATION_OUT_OF_RANGE -> VideoImportOutcome.DURATION_OUT_OF_RANGE
        ShopifyProductVideoSelector.RejectionReason.INVALID_MEDIA_ID -> VideoImportOutcome.INVALID_MEDIA_ID
    }
}
