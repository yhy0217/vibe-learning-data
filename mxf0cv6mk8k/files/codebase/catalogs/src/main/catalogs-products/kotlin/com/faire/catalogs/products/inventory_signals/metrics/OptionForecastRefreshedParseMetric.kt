package com.faire.catalogs.products.inventory_signals.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

/**
 * Tracks whether the SQS bodies the forecast-refresh Airflow DAG publishes still parse under the
 * contract catalogs reads them with.
 *
 * The DAG writes the message body and catalogs reads it through Gson with no schema shared between
 * them, so drift on either side degrades silently: Gson skips a renamed field and drops a token it
 * cannot convert, leaving a handler that acknowledges the message and recomputes nothing. That is
 * indistinguishable from a day on which no option's forecast moved. Every message is counted here,
 * successes included, so the failure *rate* is visible and an alert does not have to guess at how
 * many messages a healthy day produces.
 *
 * [Outcome] separates the ways a body can fail, because they point at different sides of the
 * contract: [Outcome.MISSING_TOKEN_LIST] means the DAG renamed or dropped the field, while
 * [Outcome.UNPARSEABLE] means the field arrived but does not hold product option tokens.
 */
internal object OptionForecastRefreshedParseMetric : LongCounterMetric<OptionForecastRefreshedParseMetric>(
    MetricDefinition(
        name = "faire.catalogs.inventory_signals.forecast_refresh.parse",
        description = "Forecast-refresh SQS messages parsed, tagged by whether the body satisfied the " +
            "data-science message contract or which part of it the body broke.",
        unit = MetricUnit.MESSAGE,
        productArea = ProductArea.INVENTORY,
        labels = listOf(Labels.OUTCOME),
    ),
) {
    fun record(outcome: Outcome) {
        increment(Labels.OUTCOME withValue outcome)
    }

    enum class Outcome {
        /** Every token in the batch converted. */
        PARSED,

        /** Some tokens converted and the rest were dropped; the batch still published. */
        PARTIALLY_PARSED,

        /** The batch held tokens and none of them converted. */
        UNPARSEABLE,

        /** The batch was a well-formed empty array: the DAG ran and selected no options. */
        EMPTY_BATCH,

        /** `product_option_tokens` was absent or null, which Gson leaves as an unset field. */
        MISSING_TOKEN_LIST,
    }

    object Labels : MetricLabels<OptionForecastRefreshedParseMetric>() {
        val OUTCOME = enumLabel<Outcome>(
            name = "outcome",
            description = "PARSED when the whole batch converted; otherwise how the body broke, which is " +
                "the part of the data-science message contract to go look at.",
        )
    }
}
