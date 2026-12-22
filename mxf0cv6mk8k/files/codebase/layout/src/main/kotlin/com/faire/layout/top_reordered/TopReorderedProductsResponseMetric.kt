package com.faire.layout.top_reordered

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.layout.top_reordered.GetTopReorderedProductsResponse.PageState
import com.faire.layout.top_reordered.GetTopReorderedProductsResponse.UnavailableReason

internal object TopReorderedProductsResponseMetric : LongCounterMetric<TopReorderedProductsResponseMetric>(
    MetricDefinition(
        name = "faire.layout.top_reordered.response",
        description = "Top Reordered List Page responses by page state, unavailable reason and page bucket",
        unit = MetricUnit.HIT,
        productArea = ProductArea.BADGES,
        labels = listOf(Labels.PAGE_STATE, Labels.UNAVAILABLE_REASON, Labels.PAGE_BUCKET),
    ),
) {
    object Labels : MetricLabels<TopReorderedProductsResponseMetric>() {
        val PAGE_STATE = enumLabel<PageState>("page_state")
        val UNAVAILABLE_REASON = enumLabelOptional<UnavailableReason>("unavailable_reason")
        val PAGE_BUCKET = enumLabelOptional<PageBucket>("page_bucket")
    }

    enum class PageBucket {
        FIRST,
        SECOND_TO_FIFTH,
        SIXTH_OR_LATER,
        ;

        companion object {
            fun of(pageNumber: Long): PageBucket = when {
                pageNumber <= 1 -> FIRST
                pageNumber <= 5 -> SECOND_TO_FIFTH
                else -> SIXTH_OR_LATER
            }
        }
    }
}
