package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CATALOG_UPDATE_REQUISITION
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.USER
import com.faire.persistence.ReadSession
import com.faire.proto.data.BulkProductImportRun.ImportStatus
import com.faire.proto.data.BulkProductImportRun.ImportType
import com.faire.proto.data.BulkProductImportRun.Mode

data class StoredImportRun(
    val brandToken: Token<BRAND>,
    val userToken: Token<USER>?,
    val type: ImportType,
    val mode: Mode?,
    val status: ImportStatus,
    val documentId: String,
    val uploadedImageCount: Long,
    val brandCatalogUpdateRequisitionToken: Token<BRAND_CATALOG_UPDATE_REQUISITION>?,
)

object BulkProductImportRunTestQueries {
    fun hasOverview(session: ReadSession, token: Token<BULK_PRODUCT_IMPORT_RUN>): Boolean {
        return CatalogsBulkProductImportRunQueries
            .findBulkOverviewCountsForImportRuns(
                session,
                listOf(CatalogsBulkProductImportRunQueries.findByToken(session, token)),
            )
            .isNotEmpty()
    }

    fun findStoredRun(session: ReadSession, token: Token<BULK_PRODUCT_IMPORT_RUN>): StoredImportRun {
        val dbRun = CatalogsBulkProductImportRunQueries.findByToken(session, token)
        return StoredImportRun(
            brandToken = dbRun.brandToken,
            userToken = dbRun.userToken,
            type = dbRun.type,
            mode = dbRun.mode,
            status = dbRun.status,
            documentId = dbRun.documentId,
            uploadedImageCount = dbRun.uploadedImageCount,
            brandCatalogUpdateRequisitionToken = dbRun.brandCatalogUpdateRequisitionToken,
        )
    }
}
