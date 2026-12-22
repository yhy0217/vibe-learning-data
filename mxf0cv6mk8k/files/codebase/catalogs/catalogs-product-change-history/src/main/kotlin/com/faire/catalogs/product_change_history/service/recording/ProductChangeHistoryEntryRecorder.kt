package com.faire.catalogs.product_change_history.service.recording

import com.faire.catalogs.product_change_history.service.recording.ProductChangeHistoryEntryPersistor.PersistResult.PERSISTED
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Main orchestrator for recording product change history entries to the database.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class ProductChangeHistoryEntryRecorder @Inject constructor(
    private val transactor: Transactor,
    private val entryEnricher: ProductChangeHistoryEntryEnricher,
    private val entryValidator: ProductChangeHistoryValidator,
    private val entryPersistor: ProductChangeHistoryEntryPersistor,
    private val instrumentation: ProductChangeHistoryRecordingInstrumentation,
    private val settingsChecker: ProductChangeHistorySettingsChecker,
) {

    fun recordEntry(rawEntry: RawProductChangeHistoryEntry) {
        // The raw entry does not contain all the data necessary to persist to the entry to the database and the extra data is not fetched
        // in the ProductChangeHistoryLogHibernateListener to minimize its latency footprint.
        val enrichedEntry = entryEnricher.enrichRawEntry(rawEntry)

        if (!settingsChecker.isRecordingEnabledForFieldType(enrichedEntry.productToken, enrichedEntry.fieldType)) {
            return
        }

        // Validation is applied directly to the enriched entry to avoid duplicate validation since the raw entry has partial data.
        entryValidator.validate(enrichedEntry)

        val persistResult = transactor.callPrimary { session ->
            entryPersistor.persist(session, enrichedEntry)
        }

        if (persistResult == PERSISTED) {
            instrumentation.recordedEntry(enrichedEntry)
        }
    }
}
