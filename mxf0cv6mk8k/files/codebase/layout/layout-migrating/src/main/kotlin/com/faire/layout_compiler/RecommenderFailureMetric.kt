package com.faire.layout_compiler

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

/**
 * Counts recommender lifecycle steps ([RecommenderFailureIsolator]) that threw and were isolated —
 * i.e. dropped instead of failing the whole page or generation job. This is the monitor requested
 * on the recommender-failure-isolation PR: isolating a failure keeps the rest of the page or job
 * working, but it also means the failure no longer surfaces as an exception, so this metric is the
 * signal to alert on instead.
 *
 * [RecommenderFailureIsolator] does not record here when the throwable resolves to a transient
 * infra failure — load shedding or an overloaded dependency (503, 429, 504, 529, or the same
 * statuses decoded from an internal RPC error), or any other condition the shared
 * [com.faire.core.common.isTransient] classifier recognizes (query/producer timeouts, Redis
 * timeouts, dropped connections, etc.). Those are not recommender bugs, and counting them would
 * make this metric (and any team ticketing wired to it) fire for someone else's capacity issue
 * instead of an actionable code problem.
 *
 * The metric's product area is only the default: each failure is recorded `withLabelsFrom` the
 * product area that owns the failing recommender, so alerts route to the right team.
 */
object RecommenderFailureMetric : LongCounterMetric<RecommenderFailureMetric>(
    MetricDefinition(
        name = "faire.layout.recommender.isolated_failure",
        description = "Counts recommender steps that threw and were isolated, by step and recommender class.",
        unit = MetricUnit.ERROR,
        productArea = ProductArea.RETAILER_LAYOUT_ELEMENTS,
        labels = listOf(Labels.STEP, Labels.RECOMMENDER_CLASS_NAME),
    ),
) {
    object Labels : MetricLabels<RecommenderFailureMetric>() {
        val STEP = enumLabel<RecommenderStep>(
            name = "step",
            description = "The recommender lifecycle step that threw.",
        )
        val RECOMMENDER_CLASS_NAME = stringLabel(
            name = "recommender_class_name",
            description = "The recommender class whose step threw.",
        )
    }
}
