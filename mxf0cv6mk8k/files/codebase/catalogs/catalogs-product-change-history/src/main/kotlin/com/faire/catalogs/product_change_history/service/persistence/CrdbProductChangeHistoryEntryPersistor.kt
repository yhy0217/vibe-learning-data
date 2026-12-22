package com.faire.catalogs.product_change_history.service.persistence

import com.faire.catalogs.persistence.CatalogsDatabase
import com.faire.catalogs.product_change_history.service.recording.EnrichedProductChangeHistoryEntry
import com.faire.catalogs.product_change_history.service.recording.ProductChangeHistoryEntryPersistor
import com.faire.catalogs.product_change_history.service.recording.ProductChangeHistoryEntryPersistor.PersistResult
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val CHANGE_HISTORY_COLUMN_MAX_LENGTH = 64

/**
 * CockroachDB implementation of ProductChangeHistoryPersistor.
 * Persists enriched product changes to the product_change_history_entries table.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class CrdbProductChangeHistoryEntryPersistor @Inject constructor(
    private val catalogsDatabase: CatalogsDatabase,
) : ProductChangeHistoryEntryPersistor {
    override fun persist(session: WriteSession, entry: EnrichedProductChangeHistoryEntry): PersistResult {
        val insertedRows = catalogsDatabase.productChangeHistoryEntryQueries.insertEntryIfAbsent(
            token = entry.token.id,
            productToken = entry.productToken.id,
            versionId = entry.versionId.take(CHANGE_HISTORY_COLUMN_MAX_LENGTH),
            changedAt = ProductChangeHistoryTimestampConverter.toColumnValue(entry.changedAt),
            entityName = entry.entityTableName,
            entityIdentifier = entry.entityIdentifier,
            changeOperation = entry.changeOperation.name,
            changeSource = entry.changeSource?.name,
            changeUserToken = entry.changeUserToken?.id,
            changeApiPartnerToken = entry.changeApiPartnerToken?.id,
            productOptionToken = entry.productOptionToken?.id,
            productOptionName = entry.productOptionName,
            fieldName = entry.fieldName,
            fieldType = entry.fieldType.name,
            beforeValue = entry.beforeValue,
            afterValue = entry.afterValue,
            mdcOp = entry.mdcOp?.take(CHANGE_HISTORY_COLUMN_MAX_LENGTH),
            mdcRop = entry.mdcRop?.take(CHANGE_HISTORY_COLUMN_MAX_LENGTH),
            inventoryLocationToken = entry.inventoryLocationToken?.id,
        ).value

        return if (insertedRows == 0L) PersistResult.ALREADY_EXISTED else PersistResult.PERSISTED
    }
}
