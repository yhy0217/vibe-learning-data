package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.RowChunk
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.WriteSession
import com.faire.proto.data.BulkProductImportRunLog

internal interface ImportLogger {
    fun logChunkErrors(chunkMetadata: ChunkMetadata, error: BulkImportError)
    fun logRowErrors(productOrOptionDataRows: List<ProductOrOptionDataRow>, error: BulkImportError)
    fun logRowErrors(productOrOptionDataRows: List<ProductOrOptionDataRow>, throwable: Throwable)
    fun logRowError(row: ProductOrOptionDataRow, error: BulkImportError, productToken: Token<PRODUCT>? = null)
    fun logRowColumnErrors(rowNumber: Int, rowKey: String?, columnErrors: List<SheetParser.ColumnError>)
    fun logRowChunkError(rowChunk: RowChunk<*, *>, error: BulkImportError)
    fun logRowWarning(row: ProductOrOptionDataRow, warning: BulkImportError)
    fun logDryRunRowNotes(productOrOptionDataRows: List<ProductOrOptionDataRow>)
    fun logProductUnchanged(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
    )

    fun logProductCreated(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
        isDraft: Boolean,
        draftOrigin: BulkProductImportRunLog.DraftOrigin? = null,
    )

    fun logProductUpdated(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
    )

    fun logProductDeleted(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
    )

    fun logRowSuccess(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
        action: BulkProductImportRunLog.EntityAction,
        draftOrigin: BulkProductImportRunLog.DraftOrigin? = null,
    )

    fun logFileError(error: BulkImportError)

    fun logRowQualityIssue(
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
        message: String,
    )
}
