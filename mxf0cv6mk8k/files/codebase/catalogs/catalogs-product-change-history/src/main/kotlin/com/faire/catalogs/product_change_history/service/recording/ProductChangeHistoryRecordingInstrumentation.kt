package com.faire.catalogs.product_change_history.service.recording

/**
 * Handles instrumentation and metrics recording for product change history entry operations.
 *
 * Implementations should be lightweight and non-blocking, as this is called synchronously
 * in the critical path after entry persistence.
 */
internal interface ProductChangeHistoryRecordingInstrumentation {
    /**
     * Records metrics after a product change history entry has been successfully persisted to the database.
     *
     * This method is called immediately after the entry is committed to capture accurate latency measurements.
     */
    fun recordedEntry(enrichedEntry: EnrichedProductChangeHistoryEntry)
}
