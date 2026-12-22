package com.faire.shop_integration.backfill

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object DefaultMinOrderQuantityBackfillMetric :
    LongCounterMetric<DefaultMinOrderQuantityBackfillMetric>(
        MetricDefinition(
            name = "faire.shop_integration.brand.shopify.default_moq_backfill.brand_link",
            description = "Count of brand links processed by the backfill that matches the default minimum order " +
                "quantity to the default case size, by outcome.",
            unit = MetricUnit.OCCURRENCE,
            productArea = ProductArea.BRAND_SHOPIFY_PREFERENCES,
            labels = listOf(
                Labels.OUTCOME,
                Labels.DRY_RUN,
            ),
        ),
    ) {
    enum class Outcome {
        UPDATED,
        SKIPPED_TOGGLE_ON,
        SKIPPED_ALREADY_MATCHING,
    }

    object Labels : MetricLabels<DefaultMinOrderQuantityBackfillMetric>() {
        val OUTCOME = enumLabel<Outcome>(
            name = "outcome",
            description = "What the backfill did, or would do in a dry run, with the brand link",
        )

        val DRY_RUN = booleanLabel(
            name = "dry_run",
            description = "Whether the backfill ran as a dry run",
        )
    }

    fun increment(outcome: Outcome, dryRun: Boolean) {
        increment(
            Labels.OUTCOME withValue outcome,
            Labels.DRY_RUN withValue dryRun,
        )
    }
}
