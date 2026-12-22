package com.faire.layout.recommendations.landing.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.proto.data.RecommendationsLandingPageType

internal object RecommendationsLandingPageRateLimitRejectionMetric :
    LongCounterMetric<RecommendationsLandingPageRateLimitRejectionMetric>(
        MetricDefinition(
            name = "faire.layout.recommendations_landing_page.rate_limit.rejection",
            description = "Counts GET /api/v3/layout/recommendations-landing-page requests rejected with 429 " +
                "because the retailer exceeded the per-retailer rate limit.",
            unit = MetricUnit.REQUEST,
            productArea = ProductArea.RECOMMENDATIONS_INFRASTRUCTURE,
            labels = listOf(Labels.RECOMMENDATION_TYPE),
        ),
    ) {
    object Labels : MetricLabels<RecommendationsLandingPageRateLimitRejectionMetric>() {
        val RECOMMENDATION_TYPE = enumLabel<RecommendationsLandingPageType>(
            name = "recommendation_type",
            description = "The recommendation type requested by the rejected request.",
        )
    }
}
