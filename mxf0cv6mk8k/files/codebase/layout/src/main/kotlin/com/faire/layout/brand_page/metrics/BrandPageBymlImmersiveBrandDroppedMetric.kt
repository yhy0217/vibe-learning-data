package com.faire.layout.brand_page.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object BrandPageBymlImmersiveBrandDroppedMetric :
    LongCounterMetric<BrandPageBymlImmersiveBrandDroppedMetric>(
        MetricDefinition(
            name = "faire.layout.brand_page.byml.immersive_brand.dropped",
            description = "Counts brands dropped while building immersive BYML brand tiles by drop reason.",
            unit = MetricUnit.ITEM,
            productArea = ProductArea.BRAND_PAGE,
            labels = listOf(Labels.REASON),
        ),
    ) {
    enum class Reason {
        MISSING_MAIN_IMAGE,
        INSUFFICIENT_PRODUCT_IMAGES,
    }

    object Labels : MetricLabels<BrandPageBymlImmersiveBrandDroppedMetric>() {
        val REASON = enumLabel<Reason>(
            name = "reason",
            description = "Why the brand was dropped from the immersive BYML carousel.",
        )
    }
}
