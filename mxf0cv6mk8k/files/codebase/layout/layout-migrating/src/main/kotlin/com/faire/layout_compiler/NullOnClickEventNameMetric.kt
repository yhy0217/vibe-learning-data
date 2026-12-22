package com.faire.layout_compiler

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.proto.data.LayoutElement

/**
 * Counts cases where `AdjustedRecommenderDataProducer` produces a `RecommenderData` with a null
 * `onClickEventName`. This is tracked cheaply with a metric (keyed by display page and recommender
 * class name) instead of an invariant/error log so it stays non-blocking and does not trip test
 * error appenders or generate alert noise for the recommender types that legitimately omit it.
 */
object NullOnClickEventNameMetric : LongCounterMetric<NullOnClickEventNameMetric>(
    MetricDefinition(
        name = "faire.layout.recommender_data.null_on_click_event_name",
        description = "Counts RecommenderData produced with a null on_click_event_name.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.RETAILER_LAYOUT_ELEMENTS,
        labels = listOf(
            Labels.DISPLAY_PAGE,
            Labels.RECOMMENDER_CLASS_NAME,
        ),
    ),
) {
    object Labels : MetricLabels<NullOnClickEventNameMetric>() {
        val DISPLAY_PAGE = enumLabelOptional<LayoutElement.DisplayPage>(
            name = "display_page",
            description = "The display page being compiled.",
        )
        val RECOMMENDER_CLASS_NAME = stringLabelOptional(
            name = "recommender_class_name",
            description = "The recommender class name of the RecommenderData missing on_click_event_name.",
        )
    }
}
