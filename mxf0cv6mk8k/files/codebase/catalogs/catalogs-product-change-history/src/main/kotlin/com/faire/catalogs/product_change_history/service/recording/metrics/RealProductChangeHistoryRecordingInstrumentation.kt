package com.faire.catalogs.product_change_history.service.recording.metrics

import com.faire.catalogs.product_change_history.service.recording.EnrichedProductChangeHistoryEntry
import com.faire.catalogs.product_change_history.service.recording.ProductChangeHistoryRecordingInstrumentation
import com.faire.core.time.Clock
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RealProductChangeHistoryRecordingInstrumentation @Inject constructor(
    private val clock: Clock,
) : ProductChangeHistoryRecordingInstrumentation {
    override fun recordedEntry(enrichedEntry: EnrichedProductChangeHistoryEntry) {
        val latencyMillis = clock.currentTimeMillis() - enrichedEntry.changedAt.millis
        ProductChangeHistoryEntryRecordingLatencyMetric.recordLatencyForEntry(latencyMillis, enrichedEntry)

        ProductChangeHistoryEntriesRecordedCounterMetric.incrementForEntry(enrichedEntry)
    }
}
