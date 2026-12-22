package com.faire.shop_integration.backfill

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object ImportRulesBackfillRowMetric : LongCounterMetric<ImportRulesBackfillRowMetric>(
    MetricDefinition(
        name = "faire.shop_integration.brand.shopify.import_rules_backfill.row",
        description = "Count of CSV rows processed by the Shopify import rules backfills, by outcome.",
        unit = MetricUnit.OCCURRENCE,
        productArea = ProductArea.BRAND_SHOPIFY_PREFERENCES,
        labels = listOf(
            Labels.BACKFILL,
            Labels.OUTCOME,
            Labels.DRY_RUN,
        ),
    ),
) {
    enum class Backfill {
        CREATE_DEFAULTS,
        UPSERT_RULES,
    }

    enum class Outcome {
        CREATED,
        UPDATED,
        UNCHANGED,
        SKIPPED,
    }

    object Labels : MetricLabels<ImportRulesBackfillRowMetric>() {
        val BACKFILL = enumLabel<Backfill>(
            name = "backfill",
            description = "The import rules backfill that processed the row",
        )

        val OUTCOME = enumLabel<Outcome>(
            name = "outcome",
            description = "What the backfill did, or would do in a dry run, with the row",
        )

        val DRY_RUN = booleanLabel(
            name = "dry_run",
            description = "Whether the backfill ran as a dry run",
        )
    }

    fun increment(backfill: Backfill, outcome: Outcome, dryRun: Boolean) {
        increment(
            Labels.BACKFILL withValue backfill,
            Labels.OUTCOME withValue outcome,
            Labels.DRY_RUN withValue dryRun,
        )
    }
}
