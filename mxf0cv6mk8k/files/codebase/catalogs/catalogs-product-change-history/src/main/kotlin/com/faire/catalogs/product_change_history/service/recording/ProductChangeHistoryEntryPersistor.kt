package com.faire.catalogs.product_change_history.service.recording

import com.faire.persistence.WriteSession

/**
 * Persists enriched product change history entries to the database.
 * This interface abstracts the persistence mechanism.
 */
internal interface ProductChangeHistoryEntryPersistor {

    /**
     * Persists the given entry to the database if it does not exist yet.
     */
    fun persist(session: WriteSession, entry: EnrichedProductChangeHistoryEntry): PersistResult

    enum class PersistResult {
        PERSISTED,
        ALREADY_EXISTED,
    }
}
