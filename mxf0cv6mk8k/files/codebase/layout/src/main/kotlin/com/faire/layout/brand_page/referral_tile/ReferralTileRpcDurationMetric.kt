package com.faire.layout.brand_page.referral_tile

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object ReferralTileRpcDurationMetric : LongDistributionMetric<ReferralTileRpcDurationMetric>(
    MetricDefinition(
        name = "faire.layout.r2b_byml_referral_tile.rpc.duration",
        description = "Duration of the brands-service SelectTopReferralCandidate call made for the brand page BYML " +
            "referral tile, by outcome.",
        unit = MetricUnit.MILLISECOND,
        productArea = ProductArea.R2B_REFERRALS,
        labels = listOf(Labels.OUTCOME),
    ),
) {
    object Labels : MetricLabels<ReferralTileRpcDurationMetric>() {
        val OUTCOME = enumLabel<Outcome>(
            name = "outcome",
            description = "Whether the call returned a tile, returned no tile, timed out, was canceled or failed.",
        )
    }

    enum class Outcome {
        TILE,
        NO_TILE,
        TIMEOUT,
        CANCELED,
        ERROR,
    }
}
