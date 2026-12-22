package com.faire.catalogs.inventory.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

/**
 * Coarse size classes for a single brand-scoped inventory reset.
 *
 * Exists so [BrandInventoryResetDurationMetric] can be read per batch size. The raw option count runs to
 * the caller's 1000-variation cap and the brand token is unbounded, so neither can be a label; this enum
 * is the widest dimension that stays bounded.
 */
internal enum class BrandInventoryResetBatchSizeBucket {
    OPTIONS_1,
    OPTIONS_2_TO_10,
    OPTIONS_11_TO_100,
    OPTIONS_101_TO_500,
    OPTIONS_OVER_500,
    ;

    internal companion object {
        fun forBatchSize(batchSize: Int): BrandInventoryResetBatchSizeBucket = when {
            batchSize <= 1 -> OPTIONS_1
            batchSize <= 10 -> OPTIONS_2_TO_10
            batchSize <= 100 -> OPTIONS_11_TO_100
            batchSize <= 500 -> OPTIONS_101_TO_500
            else -> OPTIONS_OVER_500
        }
    }
}

/**
 * Product options carried by one `InternalResetOnHandInventoryLevels` call.
 *
 * The point of the RPC is to collapse a caller's per-product loop into one batch, so this is the measure of
 * whether that is actually happening and how large the batches get. It is also the input to the write-side
 * risk: each option dirties the on-hand row, the available row it replicates into, and the committed row
 * when set, and those write intents are held for the life of their transaction.
 *
 * Recorded as a distribution rather than a labelled count because the batch size is caller-controlled up to
 * the 1000-variation request cap; bucketing lives in the histogram, not in a tag.
 */
internal object BrandInventoryResetBatchSizeMetric : LongDistributionMetric<BrandInventoryResetBatchSizeMetric>(
    MetricDefinition(
        name = "faire.catalogs.inventory.brand_reset.batch_size",
        description = "Product options per brand-scoped inventory reset request.",
        unit = MetricUnit.ITEM,
        productArea = ProductArea.INTERNAL_API_INVENTORY,
    ),
)

/**
 * Wall time for one `InternalResetOnHandInventoryLevels` call, from the ownership check to the last commit.
 *
 * Read together with [BrandInventoryResetBatchSizeMetric]: duration growing faster than batch size is the
 * signature of write contention or serialization retries, which is the failure mode this RPC's
 * one-transaction-per-batch shape could introduce. Split by
 * [Labels.BATCH_SIZE_BUCKET] so a regression confined to large batches is visible.
 */
internal object BrandInventoryResetDurationMetric : LongDistributionMetric<BrandInventoryResetDurationMetric>(
    MetricDefinition(
        name = "faire.catalogs.inventory.brand_reset.duration",
        description = "Time to apply one brand-scoped inventory reset request, by batch size class.",
        unit = MetricUnit.MILLISECOND,
        productArea = ProductArea.INTERNAL_API_INVENTORY,
        labels = listOf(Labels.BATCH_SIZE_BUCKET),
    ),
) {
    object Labels : MetricLabels<BrandInventoryResetDurationMetric>() {
        val BATCH_SIZE_BUCKET = enumLabel<BrandInventoryResetBatchSizeBucket>(
            name = "batch_size_bucket",
            description = "Size class of the batch, so duration can be compared like-for-like across requests.",
        )
    }
}
