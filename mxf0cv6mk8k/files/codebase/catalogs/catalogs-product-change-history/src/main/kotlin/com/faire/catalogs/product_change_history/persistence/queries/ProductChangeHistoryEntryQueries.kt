package com.faire.catalogs.product_change_history.persistence.queries

import com.faire.catalogs.product_change_history.persistence.entities.DbProductChangeHistoryEntry
import com.faire.catalogs.product_change_history.persistence.entities.DbProductChangeHistoryEntryTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CHANGE_HISTORY_ENTRY
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.ProductFieldChange

/**
 * Queries for [DbProductChangeHistoryEntry]. Every lookup includes the product token so it uses the primary key,
 * (product_token, token). That's why this doesn't extend EntityWithTokenQueries, whose lookups go by token alone.
 */
internal object ProductChangeHistoryEntryQueries {
    /**
     * Looks up one entry by its full primary key.
     */
    fun findByProductTokenAndTokenOrNull(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        token: Token<PRODUCT_CHANGE_HISTORY_ENTRY>,
    ): DbProductChangeHistoryEntry? {
        return session.createYawnCriteria(DbProductChangeHistoryEntryTable) { entry ->
            addEq(entry.productToken, productToken)
            addEq(entry.token, token)
        }.uniqueResult()
    }

    fun getChangeEntriesForVersion(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        versionId: String,
        enabledFieldTypes: Set<ProductFieldChange.FieldType>,
    ): List<DbProductChangeHistoryEntry> {
        return session.createYawnCriteria(DbProductChangeHistoryEntryTable) { entry ->
            addEq(entry.productToken, productToken)
            addEq(entry.versionId, versionId)
            addIn(entry.fieldType, enabledFieldTypes)
        }.list()
    }

    fun getChangeEntriesForVersions(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        versionIds: List<String>,
        enabledFieldTypes: Set<ProductFieldChange.FieldType>,
    ): List<DbProductChangeHistoryEntry> {
        if (versionIds.isEmpty()) {
            return listOf()
        }

        return session.createYawnCriteria(DbProductChangeHistoryEntryTable) { entry ->
            addEq(entry.productToken, productToken)
            addIn(entry.versionId, versionIds)
            addIn(entry.fieldType, enabledFieldTypes)
        }.list()
    }
}
