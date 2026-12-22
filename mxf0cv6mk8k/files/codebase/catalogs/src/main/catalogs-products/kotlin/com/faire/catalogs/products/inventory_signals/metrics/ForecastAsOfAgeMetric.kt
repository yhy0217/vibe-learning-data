package com.faire.catalogs.products.inventory_signals.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

/**
 * Age in days of a successfully decoded option weekly demand forecast, measured from `as_of_week`
 * to the UTC day of the decode.
 *
 * A gauge is the wrong instrument for a per-option value: the last option read would overwrite
 * every other one. A distribution keeps the median and tails across the catalog, which is what an
 * alert on "the export is a refresh cycle stale" actually needs.
 *
 * Labeled by [ModelVersionClass] rather than the raw `model_version` string so cardinality stays
 * bounded: staging fixtures (`mock-v1`), production forecasts (any other non-null version), and
 * rows with no version at all.
 */
internal object ForecastAsOfAgeMetric : LongDistributionMetric<ForecastAsOfAgeMetric>(
    MetricDefinition(
        name = "faire.catalogs.inventory_signals.demand_forecast.as_of_age",
        description = "Days between a decoded forecast's as_of_week and the UTC day it was read, " +
            "tagged by model-version class.",
        unit = MetricUnit.DAY,
        productArea = ProductArea.INVENTORY,
        labels = listOf(Labels.MODEL_VERSION_CLASS),
    ),
) {
    const val MOCK_MODEL_VERSION = "mock-v1"

    fun record(ageDays: Long, modelVersion: String?) {
        record(ageDays.toInt(), Labels.MODEL_VERSION_CLASS withValue classify(modelVersion))
    }

    private fun classify(modelVersion: String?): ModelVersionClass = when (modelVersion) {
        null -> ModelVersionClass.ABSENT
        MOCK_MODEL_VERSION -> ModelVersionClass.MOCK
        else -> ModelVersionClass.PRODUCTION
    }

    enum class ModelVersionClass {
        MOCK,
        PRODUCTION,
        ABSENT,
    }

    object Labels : MetricLabels<ForecastAsOfAgeMetric>() {
        val MODEL_VERSION_CLASS = enumLabel<ModelVersionClass>(
            name = "model_version_class",
            description = "MOCK for mock-v1 staging fixtures, PRODUCTION for any other non-null " +
                "model_version, ABSENT when the column is null.",
        )
    }
}
