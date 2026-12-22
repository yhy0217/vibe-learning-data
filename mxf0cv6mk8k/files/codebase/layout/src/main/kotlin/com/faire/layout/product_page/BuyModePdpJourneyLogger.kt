package com.faire.layout.product_page

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal enum class BuyModePdpBucket { CONTROL, TREATMENT }
internal enum class BuyModeJourneyType { NEW_TO_BRAND, RETURNING, UNKNOWN }

internal object BuyModeJourneyResolvedMetric : LongCounterMetric<BuyModeJourneyResolvedMetric>(
    MetricDefinition(
        name = "faire.layout.buy_mode_pdp.journey.resolved",
        description = "Counts eligible PDP requests by experiment bucket and brand journey.",
        unit = MetricUnit.REQUEST,
        productArea = ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS,
        labels = listOf(Labels.BUCKET, Labels.JOURNEY),
    ),
) {
    object Labels : MetricLabels<BuyModeJourneyResolvedMetric>() {
        val BUCKET = enumLabel<BuyModePdpBucket>("bucket")
        val JOURNEY = enumLabel<BuyModeJourneyType>("journey")
    }
}

@Singleton
internal class BuyModePdpJourneyLogger @Inject constructor() {
    fun resolved(bucket: BuyModePdpBucket, journey: BuyModeJourney) {
        val type = when (journey) {
            BuyModeJourney.NewToBrand -> BuyModeJourneyType.NEW_TO_BRAND
            is BuyModeJourney.Returning -> BuyModeJourneyType.RETURNING
            is BuyModeJourney.Unknown -> BuyModeJourneyType.UNKNOWN
        }
        BuyModeJourneyResolvedMetric.increment(
            BuyModeJourneyResolvedMetric.Labels.BUCKET withValue bucket,
            BuyModeJourneyResolvedMetric.Labels.JOURNEY withValue type,
        )
    }
}
