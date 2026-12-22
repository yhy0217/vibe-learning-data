package com.faire.catalogs.bulk_products.queries

import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportRun
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportRunTable
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object CatalogsBulkProductExportRunQueries :
    EntityQueries<DbCatalogsBulkProductExportRun>(DbCatalogsBulkProductExportRun::class.java) {
    fun findByBatchOperationTokens(
        session: ReadSession,
        batchOperationTokens: Collection<Token<BATCH_OPERATION>>,
    ): List<DbCatalogsBulkProductExportRun> {
        if (batchOperationTokens.isEmpty()) return listOf()

        return session.createYawnCriteria(DbCatalogsBulkProductExportRunTable) { runs ->
            addIn(runs.batchOperationToken, batchOperationTokens)
        }.list()
    }
}
