package com.faire.catalogs.bulk_products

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
    val deletedProducts = mutableListOf<Pair<ProductOrOptionDataRow, Token<PRODUCT>>>()
    val rowErrorThrowables = mutableListOf<Pair<List<ProductOrOptionDataRow>, Throwable>>()
    val rowWarnings = mutableListOf<Pair<ProductOrOptionDataRow, String>>()
    val rowWarningErrors = mutableListOf<Pair<ProductOrOptionDataRow, BulkImportError>>()
    val createdProducts = mutableListOf<CreatedProductLog>()
    val updatedProducts = mutableListOf<Pair<ProductOrOptionDataRow, Token<PRODUCT>>>()
    val unchangedProducts = mutableListOf<Pair<ProductOrOptionDataRow, Token<PRODUCT>>>()
    val rowChunkErrors = mutableListOf<Pair<RowChunk<*, *>, BulkImportError>>()

    override fun logChunkErrors(chunkMetadata: ChunkMetadata, error: BulkImportError) = Unit

    override fun logRowErrors(productOrOptionDataRows: List<ProductOrOptionDataRow>, error: BulkImportError) {
        rowErrors += productOrOptionDataRows to error
    }

    override fun logRowErrors(productOrOptionDataRows: List<ProductOrOptionDataRow>, throwable: Throwable) {
        rowErrorThrowables += productOrOptionDataRows to throwable
    }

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
    ) = Unit

    override fun logRowChunkError(rowChunk: RowChunk<*, *>, error: BulkImportError) {
        rowChunkErrors += rowChunk to error
    }

    override fun logRowWarning(row: ProductOrOptionDataRow, warning: BulkImportError) {
        rowWarnings += row to warning.localizedMessage
        rowWarningErrors += row to warning
    }

    override fun logDryRunRowNotes(productOrOptionDataRows: List<ProductOrOptionDataRow>) = Unit

    override fun logProductUnchanged(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
    ) {
        unchangedProducts += row to productToken
    }

    override fun logProductCreated(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
        isDraft: Boolean,
        draftOrigin: BulkProductImportRunLog.DraftOrigin?,
    ) {
        createdProducts += CreatedProductLog(
            row = row,
            productToken = productToken,
            isDraft = isDraft,
            draftOrigin = draftOrigin,
        )
    }

    override fun logProductUpdated(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
    ) {
        updatedProducts += row to productToken
    }

    override fun logProductDeleted(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
    ) {
        deletedProducts += row to productToken
    }

    override fun logRowSuccess(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
        action: BulkProductImportRunLog.EntityAction,
        draftOrigin: BulkProductImportRunLog.DraftOrigin?,
    ) = Unit

    override fun logFileError(error: BulkImportError) = Unit

    override fun logRowQualityIssue(
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
        message: String,
    ) = Unit

    data class CreatedProductLog(
        val row: ProductOrOptionDataRow,
        val productToken: Token<PRODUCT>,
        val isDraft: Boolean,
        val draftOrigin: BulkProductImportRunLog.DraftOrigin?,
    )
}
