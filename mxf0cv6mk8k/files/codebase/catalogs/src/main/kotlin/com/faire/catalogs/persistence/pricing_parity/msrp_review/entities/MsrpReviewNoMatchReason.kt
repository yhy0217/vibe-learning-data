package com.faire.catalogs.persistence.pricing_parity.msrp_review.entities
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItem

/** DB-side representation of why no matching product was found on the source site. */
enum class MsrpReviewNoMatchReason {
    SKU,
    SIZE_OR_DIMENSIONS,
    COLOR,
    BRAND_NAME,
    BROKEN_SOURCE_URL,
    NOT_AVAILABLE_ON_SOURCE,
    SOME_VARIANTS_MISSING,
    OTHER,
    ;

    fun toNoMatchReason(): MsrpReviewItem.NoMatchReason = when (this) {
        SKU -> MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU
        SIZE_OR_DIMENSIONS -> MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SIZE_OR_DIMENSIONS
        COLOR -> MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_COLOR
        BRAND_NAME -> MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_BRAND_NAME
        BROKEN_SOURCE_URL -> MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_BROKEN_SOURCE_URL
        NOT_AVAILABLE_ON_SOURCE -> MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_NOT_AVAILABLE_ON_SOURCE
        SOME_VARIANTS_MISSING -> MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SOME_VARIANTS_MISSING
        OTHER -> MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_OTHER
    }

    companion object {
        /** Maps a proto enum to its DB counterpart; treats null and UNKNOWN as no selection. */
        fun from(reason: MsrpReviewItem.NoMatchReason?): MsrpReviewNoMatchReason? = when (reason) {
            null,
            MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_UNKNOWN,
            -> null
            MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU -> SKU
            MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SIZE_OR_DIMENSIONS -> SIZE_OR_DIMENSIONS
            MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_COLOR -> COLOR
            MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_BRAND_NAME -> BRAND_NAME
            MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_BROKEN_SOURCE_URL -> BROKEN_SOURCE_URL
            MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_NOT_AVAILABLE_ON_SOURCE -> NOT_AVAILABLE_ON_SOURCE
            MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SOME_VARIANTS_MISSING -> SOME_VARIANTS_MISSING
            MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_OTHER -> OTHER
        }
    }
}
