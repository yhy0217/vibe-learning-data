package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.BulkImportDraftFallback
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.ChunkMetadata
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.catalogs.bulk_products.service.RowChunk
import com.faire.catalogs.bulk_products.service.SheetParser
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.proto.data.BulkProductImportRunLog
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val WARNING_MESSAGE = "Saved as Draft: image was missing"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkImportDraftFallbackTest {
    @Test
    fun `markAsDraft sets draft on every product row`() {
        val firstProductOrOptionData = ProductOrOptionData(status = ProductOrOptionStatus.PUBLISHED)
        val secondProductOrOptionData = ProductOrOptionData(status = ProductOrOptionStatus.PUBLISHED)

        BulkImportDraftFallback.markAsDraft(
            listOf(firstProductOrOptionData, secondProductOrOptionData),
        )

        assertThat(firstProductOrOptionData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(secondProductOrOptionData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
    }

    @Test
    fun `markAsDraft does not resurrect deleted rows`() {
        val deletedProductOrOptionData = ProductOrOptionData(status = ProductOrOptionStatus.DELETED)
        val publishedProductOrOptionData = ProductOrOptionData(status = ProductOrOptionStatus.PUBLISHED)

        BulkImportDraftFallback.markAsDraft(
            listOf(deletedProductOrOptionData, publishedProductOrOptionData),
        )

        assertThat(deletedProductOrOptionData.status).isEqualTo(ProductOrOptionStatus.DELETED)
        assertThat(publishedProductOrOptionData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
    }

    @Test
    fun `logWarning logs warning on the first row`() {
        val firstProductOrOptionData = ProductOrOptionData(status = ProductOrOptionStatus.DRAFT)
        val secondProductOrOptionData = ProductOrOptionData(status = ProductOrOptionStatus.DRAFT)
        val firstRow = ProductOrOptionDataRow(
            rowNumber = 2,
            productOrOptionData = firstProductOrOptionData,
            rowGroupHasErrors = false,
        )
        val secondRow = ProductOrOptionDataRow(
            rowNumber = 3,
            productOrOptionData = secondProductOrOptionData,
            rowGroupHasErrors = false,
        )
        val importLogger = RecordingWarningsImportLogger()

        BulkImportDraftFallback.logWarning(
            productOrOptionDataRows = listOf(firstRow, secondRow),
            importLogger = importLogger,
            warning = BulkImportError(englishMessage = WARNING_MESSAGE, localizedMessage = WARNING_MESSAGE),
        )

        assertThat(importLogger.rowWarnings).containsExactly(firstRow to WARNING_MESSAGE)
    }

    @Test
    fun `logWarning skips deleted rows`() {
        val deletedProductOrOptionData = ProductOrOptionData(status = ProductOrOptionStatus.DELETED)
        val draftedProductOrOptionData = ProductOrOptionData(status = ProductOrOptionStatus.DRAFT)
        val deletedRow = ProductOrOptionDataRow(
            rowNumber = 2,
            productOrOptionData = deletedProductOrOptionData,
            rowGroupHasErrors = false,
        )
        val draftedRow = ProductOrOptionDataRow(
            rowNumber = 3,
            productOrOptionData = draftedProductOrOptionData,
            rowGroupHasErrors = false,
        )
        val importLogger = RecordingWarningsImportLogger()

        BulkImportDraftFallback.logWarning(
            productOrOptionDataRows = listOf(deletedRow, draftedRow),
            importLogger = importLogger,
            warning = BulkImportError(englishMessage = WARNING_MESSAGE, localizedMessage = WARNING_MESSAGE),
        )

        assertThat(importLogger.rowWarnings).containsExactly(draftedRow to WARNING_MESSAGE)
    }
}

private class RecordingWarningsImportLogger : ImportLogger {
    val rowWarnings = mutableListOf<Pair<ProductOrOptionDataRow, String>>()

    override fun logChunkErrors(chunkMetadata: ChunkMetadata, error: BulkImportError) = Unit

    override fun logRowErrors(productOrOptionDataRows: List<ProductOrOptionDataRow>, error: BulkImportError) = Unit

    override fun logRowErrors(productOrOptionDataRows: List<ProductOrOptionDataRow>, throwable: Throwable) = Unit

    override fun logRowError(
        row: ProductOrOptionDataRow,
        error: BulkImportError,
        productToken: Token<PRODUCT>?,
    ) = Unit

    override fun logRowColumnErrors(
        rowNumber: Int,
        rowKey: String?,
        columnErrors: List<SheetParser.ColumnError>,
    ) = Unit

    override fun logRowChunkError(rowChunk: RowChunk<*, *>, error: BulkImportError) = Unit

    override fun logRowWarning(row: ProductOrOptionDataRow, warning: BulkImportError) {
        rowWarnings += row to warning.localizedMessage
    }

    override fun logDryRunRowNotes(productOrOptionDataRows: List<ProductOrOptionDataRow>) = Unit

    override fun logProductUnchanged(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
    ) = Unit

    override fun logProductCreated(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
        isDraft: Boolean,
        draftOrigin: BulkProductImportRunLog.DraftOrigin?,
    ) = Unit

    override fun logProductUpdated(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
    ) = Unit

    override fun logProductDeleted(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
    ) = Unit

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
}
