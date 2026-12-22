package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object ShopifySalesChannelRemovalSkippedMetric : LongCounterMetric<ShopifySalesChannelRemovalSkippedMetric>(
    MetricDefinition(
        name = "faire.shop_integration.brand.shopify.sales_channel_removal.skipped",
        description = "Count of Faire Sales Channel removal jobs for Shopify products that were skipped instead of " +
            "retried, with the removal recorded as a pending import preference.",
        unit = MetricUnit.OCCURRENCE,
        productArea = ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT,
        labels = listOf(
            Labels.JOB,
            Labels.SKIP_REASON,
        ),
    ),
) {
    enum class Job {
        REMOVE_SALES_CHANNEL_CHUNK,
    }

    enum class SkipReason {
        ACCESS_DENIED,
    }

    object Labels : MetricLabels<ShopifySalesChannelRemovalSkippedMetric>() {
        val JOB = enumLabel<Job>(
            name = "job",
            description = "The job that skipped the Faire Sales Channel removal",
        )

        val SKIP_REASON = enumLabel<SkipReason>(
            name = "skip_reason",
            description = "Why Shopify did not accept the Faire Sales Channel removal",
        )
    }
}
