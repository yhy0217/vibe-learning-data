package com.faire.catalogs.products.inventory_signals.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

/**
 * Tracks whether `shared.option_weekly_demand_forecast` rows still satisfy the contract catalogs
 * reads them under.
 *
 * The Data Science export and the reader agree on that contract only by convention, so drift on
 * either side degrades silently: a broken row is read as "no forecast", which is indistinguishable
 * from an option Data Science has not forecast yet. Every row read out of DynamoDB is counted here,
 * successes included, so the rejection *rate* is visible and an alert does not have to guess at how
 * many rows a healthy day produces. [Outcome] names the reason precisely enough to point at the
 * column that drifted.
 *
 * Rows are counted on decode, which happens on a cache miss rather than on every read, and options
 * with no row at all are not counted — a caller asking about an unforecast option is not evidence
 * of a broken contract.
 */
internal object OptionWeeklyDemandForecastDecodeMetric : LongCounterMetric<OptionWeeklyDemandForecastDecodeMetric>(
    MetricDefinition(
        name = "faire.catalogs.inventory_signals.demand_forecast.decode",
        description = "DynamoDB option weekly demand forecast rows decoded, tagged by whether the row satisfied " +
            "the Data Science export contract or which part of it the row broke.",
        unit = MetricUnit.ROW,
        productArea = ProductArea.INVENTORY,
        labels = listOf(Labels.OUTCOME),
    ),
) {
    fun record(outcome: Outcome) {
        increment(Labels.OUTCOME withValue outcome)
    }

    enum class Outcome {
        DECODED,
        MISSING_WEEK_START,
        MALFORMED_WEEK_START,
        WEEK_START_NOT_MONDAY,
        MISSING_AS_OF_WEEK,
        MALFORMED_AS_OF_WEEK,
        MALFORMED_UNITS_JSON,
        WRONG_WEEK_COUNT,
        NULL_WEEKLY_UNIT,
    }

    object Labels : MetricLabels<OptionWeeklyDemandForecastDecodeMetric>() {
        val OUTCOME = enumLabel<Outcome>(
            name = "outcome",
            description = "DECODED when the row satisfied the contract; otherwise the part of the contract it " +
                "broke, which is the column to go look at in the Data Science export.",
        )
    }
}
