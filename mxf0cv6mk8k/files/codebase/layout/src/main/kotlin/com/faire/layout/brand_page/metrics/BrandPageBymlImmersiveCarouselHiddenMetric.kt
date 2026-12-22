package com.faire.layout.brand_page.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object BrandPageBymlImmersiveCarouselHiddenMetric :
    LongCounterMetric<BrandPageBymlImmersiveCarouselHiddenMetric>(
        MetricDefinition(
            name = "faire.layout.brand_page.byml.immersive_carousel.hidden",
            description = "Counts immersive BYML carousels hidden below the minimum brand count during search or after tile building.",
            unit = MetricUnit.REQUEST,
            productArea = ProductArea.BRAND_PAGE,
            labels = listOf(Labels.STAGE, Labels.ASSIGNS_EXPERIMENT),
        ),
    ) {
    enum class Stage {
        SEARCH,
        TILE_BUILDING,
    }

    object Labels : MetricLabels<BrandPageBymlImmersiveCarouselHiddenMetric>() {
        val STAGE = enumLabel<Stage>(
            name = "stage",
            description = "Pipeline stage where the immersive BYML carousel fell below the minimum brand count.",
        )
        val ASSIGNS_EXPERIMENT = booleanLabel(
            name = "assigns_experiment",
            description = "Whether an invisible assignment spacer was emitted to preserve experiment bucketing.",
        )
    }
}
