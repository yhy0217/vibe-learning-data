package com.faire.catalogs.bulk_products.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

/**
 * Counts how photo planning of a bulk upload pass ended for an image matching experiment brand, once per planning of
 * a pass, so a retried or duplicated delivery of the split counts again. It lets fallbacks to in-job matching alert,
 * and has no brand, run or file label on purpose: the fallback warnings carry those.
 */
object BulkImagePassPlanOutcomeMetric : LongCounterMetric<BulkImagePassPlanOutcomeMetric>(
    MetricDefinition(
        name = "faire.brand_bulk_products.image_pass_plan_outcome",
        description = "Counts every photo planning of a bulk upload pass, by how it ended",
        unit = MetricUnit.OCCURRENCE,
        productArea = ProductArea.BULK_PRODUCT_UPLOAD,
        labels = listOf(Labels.OUTCOME),
    ),
) {
    enum class Outcome {
        /** No photo was uploaded for the run, so there was nothing to plan. */
        NO_PHOTOS,

        /** Every job carries the plan and the audit was saved. */
        PLANNED,

        /** The planner gave up on the pass and every job falls back to in-job matching. */
        PLANNER_FAILED,

        /** Listing the photos, reading the sheet, planning or saving the audit threw. */
        PLANNING_THREW,

        /** The plan did not cover, or failed to read, a job's first row: no job carries it and no audit was saved. */
        PLAN_MISSED_JOBS,
    }

    object Labels : MetricLabels<BulkImagePassPlanOutcomeMetric>() {
        val OUTCOME = enumLabel<Outcome>(name = "outcome", description = "How the photo planning of the pass ended")
    }
}
