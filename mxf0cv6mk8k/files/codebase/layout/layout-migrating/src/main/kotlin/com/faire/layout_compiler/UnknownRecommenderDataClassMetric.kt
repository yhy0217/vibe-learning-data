package com.faire.layout_compiler

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

/**
 * Counts cases where `RecommenderDataTypeAdapter` reads a JSON entry whose `recommender_class_name`
 * is not present in the `RecommenderDataTypeRegistry`. This is the most common deserialization
 * failure mode (typically caused by a renamed or removed recommender leaving orphan rows in Dynamo
 * or stale entries in the Redis cache) and is normally non-actionable, so we count it cheaply with
 * a metric instead of throwing + logging a stack trace per element.
 *
 * Use `recommender_class_name` for ad-hoc debugging via the counter; it is the recommender class
 * name (a small, bounded set), not a user-supplied value.
 */
object UnknownRecommenderDataClassMetric : LongCounterMetric<UnknownRecommenderDataClassMetric>(
    MetricDefinition(
        name = "faire.layout.recommender_data.unknown_class",
        description = "Counts RecommenderData deserialization attempts for classes missing from the registry.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.RETAILER_LAYOUT_ELEMENTS,
        labels = listOf(Labels.RECOMMENDER_CLASS_NAME),
    ),
) {
    object Labels : MetricLabels<UnknownRecommenderDataClassMetric>() {
        val RECOMMENDER_CLASS_NAME = stringLabel(
            name = "recommender_class_name",
            description = "The recommender class name that was missing from the registry.",
        )
    }
}
