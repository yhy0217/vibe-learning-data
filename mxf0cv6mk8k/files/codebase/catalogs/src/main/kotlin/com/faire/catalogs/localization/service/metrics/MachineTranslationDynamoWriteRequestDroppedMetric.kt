package com.faire.catalogs.localization.service.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object MachineTranslationDynamoWriteRequestDroppedMetric :
    LongCounterMetric<MachineTranslationDynamoWriteRequestDroppedMetric>(
        MetricDefinition(
            name = "faire.translator.business.machine_translation.dynamo_write_request_dropped",
            description = "Machine translation results committed to CRDB for which no DynamoDB write request " +
                "could be built, by reason. Each one leaves DynamoDB without that translation.",
            unit = MetricUnit.UNIT,
            productArea = ProductArea.TRANSLATIONS,
            labels = listOf(Labels.REASON),
        ),
    ) {
    enum class DropReason {
        UNPARSEABLE_FIELD_IDENTIFIER,
        UNKNOWN_LOCALIZABLE_FIELD,
        UNKNOWN_ENTITY_TABLE,
        ENTITY_NOT_FOUND,
        NOT_DYNAMO_LOCALIZABLE_WRITER,
        MISSING_LOCALIZABLE_STRING_ID,
    }

    object Labels : MetricLabels<MachineTranslationDynamoWriteRequestDroppedMetric>() {
        val REASON = enumLabel<DropReason>("reason")
    }
}
