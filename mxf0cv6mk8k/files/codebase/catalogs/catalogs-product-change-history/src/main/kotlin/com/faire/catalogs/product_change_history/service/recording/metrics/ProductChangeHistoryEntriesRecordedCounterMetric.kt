package com.faire.catalogs.product_change_history.service.recording.metrics

import com.faire.catalogs.product_change_history.service.recording.EnrichedProductChangeHistoryEntry
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.proto.data.Product
import com.faire.proto.data.ProductFieldChange

internal object ProductChangeHistoryEntriesRecordedCounterMetric : LongCounterMetric<ProductChangeHistoryEntriesRecordedCounterMetric>(
    MetricDefinition(
        name = "faire.product_change_history.entries_recorded.count",
        description = "Counter for the number of product change history recorded entries",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.PRODUCT_CHANGE_HISTORY,
        labels = listOf(
            Labels.ENTITY_NAME,
            Labels.FIELD_NAME,
            Labels.CHANGE_OPERATION,
            Labels.CHANGE_SOURCE,
        ),
    ),
) {
    fun incrementForEntry(enrichedEntry: EnrichedProductChangeHistoryEntry): Unit = increment(
        Labels.ENTITY_NAME withValue enrichedEntry.entityTableName,
        Labels.FIELD_NAME withValue enrichedEntry.fieldName,
        Labels.CHANGE_OPERATION withValue enrichedEntry.changeOperation,
        Labels.CHANGE_SOURCE withValue enrichedEntry.changeSource,
    )

    object Labels : MetricLabels<ProductChangeHistoryEntriesRecordedCounterMetric>() {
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
