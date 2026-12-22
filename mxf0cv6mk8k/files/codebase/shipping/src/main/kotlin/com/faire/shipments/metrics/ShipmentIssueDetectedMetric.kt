package com.faire.shipments.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object ShipmentIssueDetectedMetric : LongCounterMetric<ShipmentIssueDetectedMetric>(
    MetricDefinition(
        name = "faire.shipments.issue_detected",
        description = "Counts shipment issues detected by type, such as duties payment requests or return-to-sender events.",
        unit = MetricUnit.EVENT,
        productArea = ProductArea.SHIPPING,
        labels = listOf(
            Labels.ISSUE_TYPE,
        ),
    ),
) {

    enum class IssueType {
        DUTIES_PAYMENT_REQUESTED,
        RETURN_TO_SENDER,
    }

    object Labels : MetricLabels<ShipmentIssueDetectedMetric>() {
        val ISSUE_TYPE = enumLabel<IssueType>("issue_type")
    }

    fun record(issueType: IssueType) {
        increment(Labels.ISSUE_TYPE withValue issueType)
    }
}
