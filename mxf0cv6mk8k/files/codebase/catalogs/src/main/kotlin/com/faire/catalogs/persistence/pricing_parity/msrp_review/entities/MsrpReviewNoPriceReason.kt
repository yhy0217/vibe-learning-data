package com.faire.catalogs.persistence.pricing_parity.msrp_review.entities
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItem

/** DB-side representation of why no price was found on the source site. */
enum class MsrpReviewNoPriceReason {
    PRICE_MISSING_FROM_SOURCE,
    MULTIPLE_PRICES_EXIST,
    OTHER,
    ;

    fun toNoPriceReason(): MsrpReviewItem.NoPriceReason = when (this) {
        PRICE_MISSING_FROM_SOURCE -> MsrpReviewItem.NoPriceReason.NO_PRICE_REASON_PRICE_MISSING_FROM_SOURCE
        MULTIPLE_PRICES_EXIST -> MsrpReviewItem.NoPriceReason.NO_PRICE_REASON_MULTIPLE_PRICES_EXIST
        OTHER -> MsrpReviewItem.NoPriceReason.NO_PRICE_REASON_OTHER
    }

    companion object {
        /** Maps a proto enum to its DB counterpart; treats null and UNKNOWN as no selection. */
        fun from(reason: MsrpReviewItem.NoPriceReason?): MsrpReviewNoPriceReason? = when (reason) {
            null,
            MsrpReviewItem.NoPriceReason.NO_PRICE_REASON_UNKNOWN,
            -> null
            MsrpReviewItem.NoPriceReason.NO_PRICE_REASON_PRICE_MISSING_FROM_SOURCE -> PRICE_MISSING_FROM_SOURCE
            MsrpReviewItem.NoPriceReason.NO_PRICE_REASON_MULTIPLE_PRICES_EXIST -> MULTIPLE_PRICES_EXIST
            MsrpReviewItem.NoPriceReason.NO_PRICE_REASON_OTHER -> OTHER
        }
    }
}
