package com.faire.catalogs.products.sale_state.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.proto.observability.MetricUnit

internal object PrepackDraftOnlySalesPausedMetric : LongCounterMetric<PrepackDraftOnlySalesPausedMetric>(
    MetricDefinition(
        name = "faire.catalogs.products.prepack.draft_only_sales_paused",
        description = "Counts products newly set to SALES_PAUSED because their only prepack membership is a " +
            "DRAFT collection and the brand's enableOpenSizingForUnpublishedPrePacks setting is off.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.PREPACKS,
        labels = listOf(),
    ),
)
