package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.persistence.Id
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption

internal enum class BrandReviewReason {
    NO_FUTURE_SHIP_WINDOW,
    ORDER_DEADLINE_PASSED,
    FALLBACK_NOT_CONFIGURED,
}

internal sealed interface PreorderDateResolution {
    val posProductOptionId: Id<DbPosProductOption>

    data class Preorder(
        override val posProductOptionId: Id<DbPosProductOption>,
        val shipWindow: ParsedPreorderShipWindow,
        val orderDeadline: ParsedPreorderDeadlineDate?,
        val skippedDates: List<SkippedPreorderDate>,
    ) : PreorderDateResolution

    data class KeepFairePreorderDates(override val posProductOptionId: Id<DbPosProductOption>) : PreorderDateResolution

    /** [skippedDates] are the dates read from the option's preorder signal fields but not used. */
    data class NeedsBrandReview(
        override val posProductOptionId: Id<DbPosProductOption>,
        val reason: BrandReviewReason,
        val skippedDates: List<SkippedPreorderDate>,
    ) : PreorderDateResolution
}
