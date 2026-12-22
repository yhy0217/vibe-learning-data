package com.faire.catalogs.bulk_products.service

import com.faire.api.ApiException
import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.service.ChunkMetadata
import com.faire.catalogs.bulk_products.service.DbBulkProductImportRunLogFactory
import com.faire.catalogs.bulk_products.service.ImportException
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.RowChunk
import com.faire.catalogs.bulk_products.service.SharedErrorSheetArgsResolver
import com.faire.catalogs.bulk_products.service.SheetParser
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.PRODUCT
import com.faire.common.isValidTokenOf
import com.faire.common.nullIfEmpty
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.BulkProductImportRunLog
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED_DRAFT
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_DELETED
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_UNCHANGED
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_UPDATED
import com.faire.service.ServiceException
import com.google.inject.assistedinject.Assisted
import com.google.inject.assistedinject.AssistedInject

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)

internal class SheetLogger @AssistedInject internal constructor(
    @Assisted private val runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
    @Assisted private val bufferRowNotes: Boolean,
    private val transactor: Transactor,
    private val importRunLogFactory: DbBulkProductImportRunLogFactory,
    private val stringTranslator: StringTranslator,
    private val sharedErrorSheetArgsResolver: SharedErrorSheetArgsResolver,
) : ImportLogger {
    private val rowNotesAwaitingSuccess = mutableMapOf<Int, MutableList<BulkImportError>>()
    private var loggedRowError = false

    override fun logChunkErrors(chunkMetadata: ChunkMetadata, error: BulkImportError) {
        transactor.callPrimary { session -> logChunkErrors(session, chunkMetadata, error) }
    }

    fun logChunkErrors(session: WriteSession, chunkMetadata: ChunkMetadata, error: BulkImportError) {
        loggedRowError = true
        for (rowNumber in chunkMetadata.rowNumbers) {
            importRunLogFactory.createRowErrorLog(
                session,
                runToken,
                rowNumber = rowNumber,
                rowKey = chunkMetadata.chunkKey,
                rootEntityToken = chunkMetadata.chunkKey.takeIf { it.isValidTokenOf(TokenType.PRODUCT) },
                error = error,
            )
        }
    }

    override fun logRowErrors(productOrOptionDataRows: List<ProductOrOptionDataRow>, error: BulkImportError) {
        transactor.callPrimary { session ->
            for (row in productOrOptionDataRows) {
                logRowError(session, row, error)
            }
        }
    }

    override fun logRowErrors(productOrOptionDataRows: List<ProductOrOptionDataRow>, throwable: Throwable) {
        if (throwable is ImportException) {
            logRowErrors(productOrOptionDataRows, throwable.error)
            return
        }

        val rowRangeString = "${productOrOptionDataRows.first().rowNumber} - ${productOrOptionDataRows.last().rowNumber}"
        when (throwable) {
            is ApiException -> logger.warn(throwable, "Unexpected api exception processing rows $rowRangeString")
            is ServiceException -> logger.warn(throwable, "Unexpected service exception processing rows $rowRangeString")
            else -> logger.error(throwable, "Unexpected error processing rows $rowRangeString")
        }

        logRowErrors(
            productOrOptionDataRows = productOrOptionDataRows,
            error = ImportThrowableErrorResolver.resolve(throwable, stringTranslator) { sheetArg ->
                sharedErrorSheetArgsResolver.resolve(sheetArg, productOrOptionDataRows)
            } ?: stringTranslator.getError("xlsx_bulk_uploader.error.generic_product_error"),
        )
    }

    override fun logRowError(row: ProductOrOptionDataRow, error: BulkImportError, productToken: Token<PRODUCT>?) {
        transactor.callPrimary { session -> logRowError(session, row, error, productToken) }
    }

    override fun logRowColumnErrors(rowNumber: Int, rowKey: String?, columnErrors: List<SheetParser.ColumnError>) {
        loggedRowError = true
        transactor.callPrimary { session ->
            for (columnError in columnErrors) {
                importRunLogFactory.createRowErrorLog(
                    session = session,
                    bulkProductImportRunToken = runToken,
                    rowNumber = rowNumber,
                    rowKey = rowKey,
                    error = columnError.error,
                    errorColumnIdentifier = columnError.columnIdentifier,
                )
            }
        }
    }

    override fun logRowChunkError(
        rowChunk: RowChunk<*, *>,
        error: BulkImportError,
    ) {
        loggedRowError = true
        transactor.callPrimary { session ->
            for (row in rowChunk) {
                importRunLogFactory.createRowErrorLog(
                    session,
                    runToken,
                    rowNumber = row.rowNumber,
                    // Unvalidated chunks do not have keys attached to rows so use keyDisplayName which will be equivalent
                    rowKey = if (row.key.isNullOrBlank()) rowChunk.keyDisplayName else row.key,
                    error = error,
                )
            }
        }
    }

    override fun logRowWarning(row: ProductOrOptionDataRow, warning: BulkImportError) {
        if (bufferRowNotes) {
            rowNotesAwaitingSuccess.getOrPut(row.rowNumber) { mutableListOf() } += warning
            return
        }
        transactor.callPrimary { session -> logRowWarning(session, row, warning) }
    }

    override fun logDryRunRowNotes(productOrOptionDataRows: List<ProductOrOptionDataRow>) {
        if (loggedRowError) return
        val notes = productOrOptionDataRows.flatMap { row ->
            rowNotesAwaitingSuccess.remove(row.rowNumber).orEmpty().map { warning -> row to warning }
        }
        if (notes.isEmpty()) return
        transactor.callPrimary { session ->
            for ((row, warning) in notes) {
                logRowWarning(session, row, warning)
            }
        }
    }

    override fun logProductUnchanged(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
    ): Unit = logRowSuccess(session, row, productToken, ENTITY_UNCHANGED)

    override fun logProductCreated(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
        isDraft: Boolean,
        draftOrigin: BulkProductImportRunLog.DraftOrigin?,
    ): Unit = logRowSuccess(
        session,
        row,
        productToken,
        if (isDraft) ENTITY_CREATED_DRAFT else ENTITY_CREATED,
        draftOrigin = if (isDraft) draftOrigin else null,
    )

    override fun logProductUpdated(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
    ): Unit = logRowSuccess(session, row, productToken, ENTITY_UPDATED)

    override fun logProductDeleted(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
    ): Unit = logRowSuccess(session, row, productToken, ENTITY_DELETED)

    override fun logRowSuccess(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
        action: BulkProductImportRunLog.EntityAction,
        draftOrigin: BulkProductImportRunLog.DraftOrigin?,
    ) {
        rowNotesAwaitingSuccess[row.rowNumber]?.forEach { warning -> logRowWarning(session, row, warning) }
        importRunLogFactory.createRowSuccessLog(
            session,
            runToken,
            rowNumber = row.rowNumber,
            rowKey = checkNotNull(row.getRowKey().nullIfEmpty()) { "Successful row must have a key" },
            rootEntityToken = productToken.id,
            action = action,
            draftOrigin = draftOrigin,
        )
    }

    override fun logFileError(error: BulkImportError) {
        transactor.callPrimary { session -> importRunLogFactory.createFileErrorLog(session, runToken, error) }
    }

    override fun logRowQualityIssue(row: ProductOrOptionDataRow, productToken: Token<PRODUCT>, message: String) {
        transactor.callPrimary { session -> logRowQualityIssue(session, row, productToken, message) }
    }

    private fun logRowError(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        error: BulkImportError,
        productToken: Token<PRODUCT>? = null,
    ) {
        loggedRowError = true
        val rowKey = row.getRowKey()
        importRunLogFactory.createRowErrorLog(
            session,
            runToken,
            rowNumber = row.rowNumber,
            rowKey = rowKey,
            rootEntityToken = productToken?.id ?: rowKey.takeIf { it.isValidTokenOf(TokenType.PRODUCT) },
            error = error,
        )
    }

    private fun logRowWarning(session: WriteSession, row: ProductOrOptionDataRow, warning: BulkImportError) {
        val rowKey = row.getRowKey()
        importRunLogFactory.createRowWarningLog(
            session,
            runToken,
            rowNumber = row.rowNumber,
            rowKey = rowKey,
            rootEntityToken = rowKey.takeIf { it.isValidTokenOf(TokenType.PRODUCT) },
            statusMessage = warning.localizedMessage,
            englishStatusMessage = warning.englishMessage.nullIfEmpty(),
            errorColumnIdentifier = warning.columnIdentifier,
            errorCode = warning.code,
        )
    }

    private fun logRowQualityIssue(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
        statusMessage: String,
    ) {
        val rowKey = row.getRowKey()
        importRunLogFactory.createRowListingQualityWarning(
            session,
            runToken,
            rowNumber = row.rowNumber,
            rowKey = rowKey,
            rootEntityToken = productToken.id,
            statusMessage = statusMessage,
        )
    }

    interface Factory {
        fun create(runToken: Token<BULK_PRODUCT_IMPORT_RUN>, bufferRowNotes: Boolean): SheetLogger
    }
}
