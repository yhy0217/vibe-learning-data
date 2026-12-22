package com.faire.vendor.ups.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

object UpsLeadTnOutputCsvRowProcessedMetric : LongCounterMetric<UpsLeadTnOutputCsvRowProcessedMetric>(
    MetricDefinition(
        name = "faire.shipping.ups_lead_tn_output_csv_row_processed",
        description = "Counts successfully parsed UPS LeadTN output CSV rows.",
        unit = MetricUnit.EVENT,
        productArea = ProductArea.SHIPPING,
        labels = listOf(),
    ),
) {
    fun record() {
        increment()
    }
}

object UpsLeadTnOutputCsvRowIgnoredMetric : LongCounterMetric<UpsLeadTnOutputCsvRowIgnoredMetric>(
    MetricDefinition(
        name = "faire.shipping.ups_lead_tn_output_csv_row_ignored",
        description = "Counts ignored UPS LeadTN output CSV rows by reason.",
        unit = MetricUnit.EVENT,
        productArea = ProductArea.SHIPPING,
        labels = listOf(
            Labels.REASON,
        ),
    ),
) {
    enum class Reason {
        BOTH_VALUES_EMPTY,
        // No longer emitted (partial rows use UpsLeadTnOutputCsvRowRetryQueuedMetric). Retained for historical Datadog `reason` tags.
        MISSING_CHILD_TRACKING_NUMBER,
        MISSING_LEAD_TRACKING_NUMBER,
    }

    object Labels : MetricLabels<UpsLeadTnOutputCsvRowIgnoredMetric>() {
        val REASON = enumLabel<Reason>("reason")
    }

    fun record(reason: Reason) {
        increment(Labels.REASON withValue reason)
    }
}

object UpsLeadTnOutputCsvRowRetryQueuedMetric : LongCounterMetric<UpsLeadTnOutputCsvRowRetryQueuedMetric>(
    MetricDefinition(
        name = "faire.shipping.ups_lead_tn_output_csv_row_retry_queued",
        description = "Counts UPS LeadTN output CSV rows with a single tracking number queued for LeadTN input retry.",
        unit = MetricUnit.EVENT,
        productArea = ProductArea.SHIPPING,
        labels = listOf(
            Labels.MISSING_FIELD,
        ),
    ),
) {
    enum class MissingField {
        LEAD_TRACKING_NUMBER,
        CHILD_TRACKING_NUMBER,
    }

    object Labels : MetricLabels<UpsLeadTnOutputCsvRowRetryQueuedMetric>() {
        val MISSING_FIELD = enumLabel<MissingField>("missing_field")
    }

    fun record(missingField: MissingField) {
        increment(Labels.MISSING_FIELD withValue missingField)
    }
}
