package com.faire.layout.brand_page.referral_tile

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object ReferralTileImageFallbackMetric : LongCounterMetric<ReferralTileImageFallbackMetric>(
    MetricDefinition(
        name = "faire.layout.r2b_byml_referral_tile.image_fallback",
        description = "Immersive R2B referral tiles hidden because fewer than four tile images were found; expected to stay at zero.",
        unit = MetricUnit.REQUEST,
        productArea = ProductArea.R2B_REFERRALS,
        labels = listOf(Labels.REASON),
    ),
) {
    object Labels : MetricLabels<ReferralTileImageFallbackMetric>() {
        val REASON = enumLabel<Reason>(
            name = "reason",
            description = "Why the four images could not be selected.",
        )
    }

    enum class Reason {
        C1_NOT_FOUND,
        TOO_FEW_IMAGES,
    }
}
