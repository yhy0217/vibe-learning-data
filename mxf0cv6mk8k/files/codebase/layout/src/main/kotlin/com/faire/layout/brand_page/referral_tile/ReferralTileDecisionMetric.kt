package com.faire.layout.brand_page.referral_tile

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.proto.data.ReferralCandidate
import com.faire.referrals.r2b.R2BOneClickReferralTileArm

internal object ReferralTileDecisionMetric : LongCounterMetric<ReferralTileDecisionMetric>(
    MetricDefinition(
        name = "faire.layout.r2b_byml_referral_tile.decision",
        description = "Backend decisions for the R2B referral tile in the brand page BYML carousel, one per rendered carousel.",
        unit = MetricUnit.REQUEST,
        productArea = ProductArea.R2B_REFERRALS,
        labels = listOf(Labels.DECISION, Labels.VARIANT, Labels.ENTRY_POINT, Labels.SOURCE_TYPE),
    ),
) {
    object Labels : MetricLabels<ReferralTileDecisionMetric>() {
        val DECISION = enumLabel<ReferralTileDecision>(
            name = "decision",
            description = "Whether the tile was served or why it was withheld.",
        )
        val VARIANT = enumLabel<Variant>(
            name = "variant",
            description = "The experiment arm, or unassigned when the retailer was never eligible for assignment.",
        )
        val ENTRY_POINT = enumLabel<ReferralCandidate.EntryPoint>(
            name = "entry_point",
            description = "The surface the tile was decided for.",
        )
        val SOURCE_TYPE = enumLabelOptional<ReferralTileSourceType>(
            name = "source_type",
            description = "The source of the row the decision is about; absent when no row was eligible.",
        )
    }

    enum class Variant {
        TREATMENT,
        CONTROL,
        UNASSIGNED,
        ;

        companion object {
            fun of(arm: R2BOneClickReferralTileArm?): Variant = when (arm) {
                R2BOneClickReferralTileArm.TREATMENT -> TREATMENT
                R2BOneClickReferralTileArm.CONTROL -> CONTROL
                R2BOneClickReferralTileArm.KILL_SWITCH_OFF, null -> UNASSIGNED
            }
        }
    }
}
