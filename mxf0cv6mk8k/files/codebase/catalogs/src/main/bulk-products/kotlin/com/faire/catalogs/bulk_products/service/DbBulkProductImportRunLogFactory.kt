package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunLog
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.common.Token
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.external.DbBatchOperationItem
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.BulkProductImportIssue
import com.faire.proto.data.BulkProductImportRunLog
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_LISTING_QUALITY_WARNING
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class DbBulkProductImportRunLogFactory @Inject constructor(
    private val dbCatalogsBulkProductImportRunLogFactory: DbCatalogsBulkProductImportRunLog.Factory,
) {
    fun createRowSuccessLog(
        session: WriteSession,
        bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        rowNumber: Int,
        rowKey: String,
        rootEntityToken: String,
        action: BulkProductImportRunLog.EntityAction,
        draftOrigin: BulkProductImportRunLog.DraftOrigin? = null,
    ): DbCatalogsBulkProductImportRunLog {
        return create(
            session = session,
            bulkProductImportRunToken = bulkProductImportRunToken,
            status = BulkProductImportRunLog.ImportStatus.ROW_SUCCESS,
            rowNumber = rowNumber,
            rowKey = rowKey,
            rootEntityToken = rootEntityToken,
            action = action,
            draftOrigin = draftOrigin,
        )
    }

    fun createRowErrorLog(
        session: WriteSession,
        bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        rowNumber: Int,
        rowKey: String? = null,
        rootEntityToken: String? = null,
        error: BulkImportError,
        errorColumnIdentifier: String? = null,
    ): DbCatalogsBulkProductImportRunLog {
        return create(
            session = session,
            bulkProductImportRunToken = bulkProductImportRunToken,
            status = BulkProductImportRunLog.ImportStatus.ERROR_INVALID_ROW,
            rowNumber = rowNumber,
            rowKey = rowKey,
            rootEntityToken = rootEntityToken,
            statusMessage = error.localizedMessage,
            englishStatusMessage = error.englishMessage,
            errorColumnIdentifier = errorColumnIdentifier ?: error.columnIdentifier,
            errorCode = error.code,
        )
    }

    fun createRowWarningLog(
        session: WriteSession,
        bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        rowNumber: Int,
        rowKey: String? = null,
        rootEntityToken: String? = null,
        statusMessage: String,
        englishStatusMessage: String? = null,
        errorColumnIdentifier: String? = null,
        errorCode: BulkProductImportIssue.Code? = null,
    ): DbCatalogsBulkProductImportRunLog {
        return create(
            session = session,
            bulkProductImportRunToken = bulkProductImportRunToken,
            status = BulkProductImportRunLog.ImportStatus.ROW_WARNING,
            rowNumber = rowNumber,
            rowKey = rowKey,
            rootEntityToken = rootEntityToken,
            statusMessage = statusMessage,
            englishStatusMessage = englishStatusMessage,
            errorColumnIdentifier = errorColumnIdentifier,
            errorCode = errorCode,
        )
    }

    fun createFileErrorLog(
        session: WriteSession,
        bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        error: BulkImportError,
    ): DbCatalogsBulkProductImportRunLog {
        return create(
            session = session,
            bulkProductImportRunToken = bulkProductImportRunToken,
            status = BulkProductImportRunLog.ImportStatus.ERROR_INVALID_FILE,
            statusMessage = error.localizedMessage,
            englishStatusMessage = error.englishMessage,
            errorCode = error.code,
        )
    }

    /** Reports one product-group error per lost batch item without assigning it to a spreadsheet row. */
    fun createLostProductGroupErrorLog(
        session: WriteSession,
        bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        batchItemId: Id<DbBatchOperationItem>,
        error: BulkImportError,
    ): DbCatalogsBulkProductImportRunLog {
        return create(
            session = session,
            bulkProductImportRunToken = bulkProductImportRunToken,
            status = BulkProductImportRunLog.ImportStatus.ERROR_INVALID_ROW,
            rowKey = "lost-item:${batchItemId.longValue()}",
            statusMessage = error.localizedMessage,
            englishStatusMessage = error.englishMessage,
            errorCode = error.code,
        )
    }

    fun createRowListingQualityWarning(
        session: WriteSession,
        bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        rowNumber: Int,
        rowKey: String,
        rootEntityToken: String,
        statusMessage: String,
    ): DbCatalogsBulkProductImportRunLog {
        return create(
            session = session,
            bulkProductImportRunToken = bulkProductImportRunToken,
            status = ROW_LISTING_QUALITY_WARNING,
            rowNumber = rowNumber,
            rowKey = rowKey,
            rootEntityToken = rootEntityToken,
            statusMessage = statusMessage,
        )
    }

    private fun create(
        session: WriteSession,
        bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        status: BulkProductImportRunLog.ImportStatus,
        rowNumber: Int? = null,
        rowKey: String? = null,
        rootEntityToken: String? = null,
        action: BulkProductImportRunLog.EntityAction? = null,
        statusMessage: String? = null,
        englishStatusMessage: String? = null,
        errorColumnIdentifier: String? = null,
        errorCode: BulkProductImportIssue.Code? = null,
        draftOrigin: BulkProductImportRunLog.DraftOrigin? = null,
    ): DbCatalogsBulkProductImportRunLog {
        return dbCatalogsBulkProductImportRunLogFactory.create(
            session = session,
            token = Token.generate(),
            bulkProductImportRun = session.load(DbCatalogsBulkProductImportRun::class.java, bulkProductImportRunToken),
            status = status,
            rowKey = rowKey,
            statusMessage = statusMessage,
            englishStatusMessage = englishStatusMessage,
            errorColumnIdentifier = errorColumnIdentifier,
            errorCode = errorCode,
            rowNumber = rowNumber,
            rootEntityAction = action,
            draftOrigin = draftOrigin,
            rootEntityToken = rootEntityToken,
        )
    }
}
