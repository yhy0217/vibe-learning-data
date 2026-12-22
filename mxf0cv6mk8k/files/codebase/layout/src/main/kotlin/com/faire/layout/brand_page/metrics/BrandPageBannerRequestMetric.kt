package com.faire.layout.brand_page.metrics

import com.faire.brand_view.BrandViewBannerResponse.Surface
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object BrandPageBannerRequestMetric :
    LongCounterMetric<BrandPageBannerRequestMetric>(
        MetricDefinition(
            name = "faire.layout.brand_page.banner.request",
            description = "Counts brand banner requests by the surface asking for it and whether a banner was returned.",
            unit = MetricUnit.REQUEST,
            productArea = ProductArea.BRAND_PAGE_HEADER,
            labels = listOf(Labels.SURFACE, Labels.HAS_BANNER),
        ),
    ) {
    object Labels : MetricLabels<BrandPageBannerRequestMetric>() {
        val SURFACE = enumLabel<Surface>(
            name = "surface",
            description = "The surface that requested the brand banner.",
        )
        val HAS_BANNER = booleanLabel(
            name = "has_banner",
            description = "Whether a banner was returned.",
        )
    }
}
