package com.faire.catalogs.product_change_history.service.recording.metrics

import com.faire.catalogs.product_change_history.service.recording.EnrichedProductChangeHistoryEntry
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.proto.data.Product
import com.faire.proto.data.ProductFieldChange

internal object ProductChangeHistoryEntryRecordingLatencyMetric : LongDistributionMetric<ProductChangeHistoryEntryRecordingLatencyMetric>(
    MetricDefinition(
        name = "faire.product_change_history.entry_recording_latency.distribution",
        description = "Measures the latency from change detection to recording",
        unit = MetricUnit.MILLISECOND,
        productArea = ProductArea.PRODUCT_CHANGE_HISTORY,
        labels = listOf(
            Labels.ENTITY_NAME,
            Labels.FIELD_NAME,
            Labels.CHANGE_OPERATION,
            Labels.CHANGE_SOURCE,
        ),
    ),
) {
    fun recordLatencyForEntry(latencyMillis: Long, enrichedEntry: EnrichedProductChangeHistoryEntry) = record(
        value = latencyMillis,
        Labels.ENTITY_NAME withValue enrichedEntry.entityTableName,
        Labels.FIELD_NAME withValue enrichedEntry.fieldName,
        Labels.CHANGE_OPERATION withValue enrichedEntry.changeOperation,
        Labels.CHANGE_SOURCE withValue enrichedEntry.changeSource,
    )

    object Labels : MetricLabels<ProductChangeHistoryEntryRecordingLatencyMetric>() {
        val ENTITY_NAME = stringLabel(
            name = "entity_name",
            description = "The entity name the product change is related to",
        )
        val FIELD_NAME = stringLabel(
            name = "field_name",
            description = "The field name the product change is related to",
        )
        val CHANGE_OPERATION = enumLabel<ProductFieldChange.ChangeOperation>(
            name = "change_operation",
            description = "The type of operation that caused the change",
        )
        val CHANGE_SOURCE = enumLabelOptional<Product.CreatedWith>(
            name = "change_source",
            description = "The tool which the product change was made with",
        )
    }
}
