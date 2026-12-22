package com.faire.catalogs.prepack.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object PublishPrepacksS3BackfillMetric : LongCounterMetric<PublishPrepacksS3BackfillMetric>(
    MetricDefinition(
        name = "faire.catalogs.prepacks.publish_s3_backfill",
        description = "Counts lines processed by CatalogsPublishPrepacksS3Backfill, by outcome.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.PREPACKS,
        labels = listOf(Labels.RESULT, Labels.DRY_RUN),
    ),
) {
    fun record(result: Result, dryRun: Boolean) {
        increment(
            Labels.RESULT withValue result,
            Labels.DRY_RUN withValue dryRun,
        )
    }

    enum class Result {
        PUBLISHED,
        ALREADY_PUBLISHED,
        AUTO_DRAFTED,
        SKIPPED_DELETED,
        NOT_FOUND,
        INVALID_TOKEN,
        BLANK_LINE,
        VALIDATION_FAILED,
    }

    object Labels : MetricLabels<PublishPrepacksS3BackfillMetric>() {
        val RESULT = enumLabel<Result>("result")
        val DRY_RUN = booleanLabel("dry_run")
    }
}
