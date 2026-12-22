package com.faire.catalogs.bulk_products.validators

import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.ChunkMetadata
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.RowChunk
import com.faire.catalogs.bulk_products.service.SheetParser
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.WriteSession
import com.faire.proto.data.BulkProductImportRunLog

internal class RecordingImportLogger : ImportLogger {
    val rowErrors = mutableListOf<Pair<List<ProductOrOptionDataRow>, BulkImportError>>()
    val rowWarnings = mutableListOf<Pair<ProductOrOptionDataRow, BulkImportError>>()
    val rowWarningMessages: List<Pair<ProductOrOptionDataRow, String>>
        get() = rowWarnings.map { (row, warning) -> row to warning.localizedMessage }

    override fun logChunkErrors(chunkMetadata: ChunkMetadata, error: BulkImportError): Unit = Unit

    override fun logRowErrors(productOrOptionDataRows: List<ProductOrOptionDataRow>, error: BulkImportError) {
        rowErrors += productOrOptionDataRows to error
    }

    override fun logRowErrors(productOrOptionDataRows: List<ProductOrOptionDataRow>, throwable: Throwable): Unit = Unit

    override fun logRowError(
        row: ProductOrOptionDataRow,
        error: BulkImportError,
        productToken: Token<PRODUCT>?,
    ) {
        rowErrors += listOf(row) to error
    }

    override fun logRowColumnErrors(
        rowNumber: Int,
        rowKey: String?,
        columnErrors: List<SheetParser.ColumnError>,
    ): Unit = Unit

    override fun logRowChunkError(rowChunk: RowChunk<*, *>, error: BulkImportError): Unit = Unit

    override fun logRowWarning(row: ProductOrOptionDataRow, warning: BulkImportError) {
        rowWarnings += row to warning
    }

    override fun logDryRunRowNotes(productOrOptionDataRows: List<ProductOrOptionDataRow>): Unit = Unit

    override fun logProductUnchanged(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
    ): Unit = Unit

    override fun logProductCreated(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
        isDraft: Boolean,
        draftOrigin: BulkProductImportRunLog.DraftOrigin?,
    ): Unit = Unit

    override fun logProductUpdated(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
    ): Unit = Unit

    override fun logProductDeleted(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
    ): Unit = Unit

    override fun logRowSuccess(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
        action: BulkProductImportRunLog.EntityAction,
        draftOrigin: BulkProductImportRunLog.DraftOrigin?,
    ): Unit = Unit

    override fun logFileError(error: BulkImportError): Unit = Unit

    override fun logRowQualityIssue(
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
        message: String,
    ): Unit = Unit
}
