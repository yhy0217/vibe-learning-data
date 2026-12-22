package com.faire.shop_integration.backfill

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object ShopifyProductVideoImportOutcomeMetric : LongCounterMetric<ShopifyProductVideoImportOutcomeMetric>(
    MetricDefinition(
        name = "faire.shop_integration.brand.shopify.product_video_import.outcome",
        description = "Count of outcomes recorded by the Shopify product video import backfill, by outcome and run type.",
        unit = MetricUnit.OCCURRENCE,
        productArea = ProductArea.VIDEOS,
        labels = listOf(
            Labels.OUTCOME,
            Labels.RUN_TYPE,
            Labels.DRY_RUN,
            Labels.COMPLETED,
        ),
    ),
) {
    enum class RunType {
        PILOT,
        FULL,
    }

    object Labels : MetricLabels<ShopifyProductVideoImportOutcomeMetric>() {
        val OUTCOME = enumLabel<VideoImportOutcome>(
            name = "outcome",
            description = "The outcome recorded by the backfill",
        )

        val RUN_TYPE = enumLabel<RunType>(
            name = "run_type",
            description = "PILOT when the run is restricted to listed POS links, FULL otherwise",
        )

        val DRY_RUN = booleanLabel(
            name = "dry_run",
            description = "Whether the backfill ran as a dry run",
        )

        val COMPLETED = booleanLabel(
            name = "completed",
            description = "False when the batch failed partway, so the counts are partial and the batch is retried",
        )
    }

    fun record(outcome: VideoImportOutcome, amount: Int, runType: RunType, dryRun: Boolean, completed: Boolean) {
        record(
            amount.toLong(),
            Labels.OUTCOME withValue outcome,
            Labels.RUN_TYPE withValue runType,
            Labels.DRY_RUN withValue dryRun,
            Labels.COMPLETED withValue completed,
        )
    }
}
