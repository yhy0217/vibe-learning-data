package com.faire.shop_integration.link.brand.sync.shopify

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object ShopifyPerformanceTrackingCollectionCreateFailedMetric :
    LongCounterMetric<ShopifyPerformanceTrackingCollectionCreateFailedMetric>(
        MetricDefinition(
            name = "faire.shop_integration.brand.shopify.performance_tracking_collection.create_failed",
            description = "Count of Shopify collectionCreate calls for the performance tracking collection that did " +
                "not return a collection, by why Shopify rejected it and what the job did next.",
            unit = MetricUnit.OCCURRENCE,
            productArea = ProductArea.BRAND_SHOPIFY_PERFORMANCE_TRACKING,
            labels = listOf(Labels.REASON, Labels.NEXT_STEP),
        ),
    ) {
    enum class Reason {
        HANDLE_REJECTED,
        OTHER_USER_ERROR,
        NO_COLLECTION_RETURNED,
    }

    enum class NextStep {
        RETRY_WITH_GENERATED_HANDLE,
        ABORT,
    }

    object Labels : MetricLabels<ShopifyPerformanceTrackingCollectionCreateFailedMetric>() {
        val REASON = enumLabel<Reason>(
            name = "reason",
            description = "Why Shopify did not create the collection, based on its userErrors",
        )

        val NEXT_STEP = enumLabel<NextStep>(
            name = "next_step",
            description = "Whether the job retried with a generated handle or aborted",
        )
    }
}
