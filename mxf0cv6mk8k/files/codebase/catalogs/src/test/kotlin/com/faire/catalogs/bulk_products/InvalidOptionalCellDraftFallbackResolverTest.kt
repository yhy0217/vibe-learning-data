package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MADE_IN_COUNTRY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SKU
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_TESTER_PRICE
import com.faire.catalogs.bulk_products.service.BulkImportDraftIssueNotes
import com.faire.catalogs.bulk_products.service.BulkImportDraftIssueNotes.CONVERSION_INVALID_VALUE
import com.faire.catalogs.bulk_products.service.BulkImportDraftIssueNotes.CONVERSION_VALUE_TOO_LONG
import com.faire.catalogs.bulk_products.service.BulkImportDraftIssueNotes.EDIT_INVALID_VALUE
import com.faire.catalogs.bulk_products.service.BulkImportDraftIssueNotes.REQUESTED_INVALID_VALUE
import com.faire.catalogs.bulk_products.service.InvalidOptionalCell
import com.faire.catalogs.bulk_products.service.InvalidOptionalCellDraftFallbackResolver
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.catalogs.bulk_products.validators.RecordingImportLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.proto.data.BulkProductImportIssue.Code.DRAFT_INVALID_VALUE
import com.faire.proto.data.BulkProductImportIssue.Code.DRAFT_VALUE_TOO_LONG
import com.faire.proto.data.Product
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val INVALID_PRODUCT_TYPE = "Blankets and Throws"
private const val PRODUCT_TYPE_HEADER = "Product Type"
private const val INVALID_COUNTRY = "Narnia"
private const val COUNTRY_HEADER = "Made In"
private val LONG_SKU = "a".repeat(192)
private const val SKU_HEADER = "SKU"
private const val CONVERSION_MESSAGE = "Saved as Draft: invalid value"
private const val CONVERSION_COUNTRY_MESSAGE = "Saved as Draft: invalid country"
private const val CONVERSION_TOO_LONG_MESSAGE = "Saved as Draft: too long"
private const val REQUESTED_MESSAGE = "Draft: invalid value"
private const val EDIT_MESSAGE = "Kept existing value"
private const val INVALID_TESTER_PRICE = "abc"
private const val TESTER_PRICE_HEADER = "Tester Price (USD)"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class InvalidOptionalCellDraftFallbackResolverTest {
    private val invalidProductType = InvalidOptionalCell(
        columnIdentifier = PRODUCT_TYPE,
        columnDisplayName = PRODUCT_TYPE_HEADER,
        value = INVALID_PRODUCT_TYPE,
    )
    private val invalidCountry = InvalidOptionalCell(
        columnIdentifier = MADE_IN_COUNTRY,
        columnDisplayName = COUNTRY_HEADER,
        value = INVALID_COUNTRY,
    )
    private val longSku = InvalidOptionalCell(
        columnIdentifier = SKU,
        columnDisplayName = SKU_HEADER,
        value = LONG_SKU,
    )
    private val productTypeArgs = mapOf("value" to INVALID_PRODUCT_TYPE, "column" to PRODUCT_TYPE_HEADER)
    private val skuArgs = mapOf("value" to LONG_SKU, "column" to SKU_HEADER)
    private val stringTranslator = mockk<StringTranslator>(relaxed = true) {
        every { get(CONVERSION_INVALID_VALUE, productTypeArgs) } returns CONVERSION_MESSAGE
        every {
            get(CONVERSION_INVALID_VALUE, mapOf("value" to INVALID_COUNTRY, "column" to COUNTRY_HEADER))
        } returns CONVERSION_COUNTRY_MESSAGE
        every { get(CONVERSION_VALUE_TOO_LONG, skuArgs) } returns CONVERSION_TOO_LONG_MESSAGE
        every { get(REQUESTED_INVALID_VALUE, productTypeArgs) } returns REQUESTED_MESSAGE
        every {
            get(EDIT_INVALID_VALUE, mapOf("value" to INVALID_TESTER_PRICE, "column" to TESTER_PRICE_HEADER))
        } returns EDIT_MESSAGE
    }
    private val resolver = InvalidOptionalCellDraftFallbackResolver(stringTranslator)
    private val logger = RecordingImportLogger()

    @Test
    fun `drafts every non-deleted row of a new product and logs the dropped value on its row`() {
        val invalidRow = row(
            rowNumber = 0,
            data = ProductOrOptionData(
                status = ProductOrOptionStatus.PUBLISHED,
                invalidOptionalCells = listOf(invalidProductType),
            ),
        )
        val siblingRow = row(rowNumber = 1, data = ProductOrOptionData(status = ProductOrOptionStatus.PUBLISHED))
        val deletedRow = row(rowNumber = 2, data = ProductOrOptionData(status = ProductOrOptionStatus.DELETED))

        applyFallback(listOf(invalidRow, siblingRow, deletedRow))

        assertThat(listOf(invalidRow, siblingRow, deletedRow).map { it.productOrOptionData.status }).containsExactly(
            ProductOrOptionStatus.DRAFT,
            ProductOrOptionStatus.DRAFT,
            ProductOrOptionStatus.DELETED,
        )
        assertThat(logger.rowWarningMessages).containsExactly(invalidRow to CONVERSION_MESSAGE)
    }

    @Test
    fun `uses requested draft copy when the sheet already marked the row Draft`() {
        val invalidRow = row(
            rowNumber = 0,
            data = ProductOrOptionData(
                status = ProductOrOptionStatus.DRAFT,
                invalidOptionalCells = listOf(invalidProductType),
            ),
        )

        applyFallback(listOf(invalidRow))

        assertThat(invalidRow.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(logger.rowWarningMessages).containsExactly(invalidRow to REQUESTED_MESSAGE)
    }

    @Test
    fun `does not draft a published sibling when only an already-Draft row dropped a cell`() {
        val draftRow = row(
            rowNumber = 0,
            data = ProductOrOptionData(
                status = ProductOrOptionStatus.DRAFT,
                invalidOptionalCells = listOf(invalidProductType),
            ),
        )
        val publishedRow = row(rowNumber = 1, data = ProductOrOptionData(status = ProductOrOptionStatus.PUBLISHED))

        applyFallback(listOf(draftRow, publishedRow))

        assertThat(publishedRow.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(logger.rowWarningMessages).containsExactly(draftRow to REQUESTED_MESSAGE)
    }

    @Test
    fun `keeps an existing product published and notes its dropped tester price`() {
        val invalidRow = row(
            rowNumber = 0,
            data = ProductOrOptionData(
                existingProduct = Product(lifecycleState = Product.LifecycleState.PUBLISHED),
                status = ProductOrOptionStatus.ACTIVE,
                invalidOptionalCells = listOf(
                    InvalidOptionalCell(
                        columnIdentifier = USD_TESTER_PRICE,
                        columnDisplayName = TESTER_PRICE_HEADER,
                        value = INVALID_TESTER_PRICE,
                    ),
                ),
            ),
        )

        applyFallback(listOf(invalidRow))

        assertThat(invalidRow.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.ACTIVE)
        assertThat(logger.rowWarningMessages).containsExactly(invalidRow to EDIT_MESSAGE)
    }

    @Test
    fun `logs one warning per dropped cell`() {
        val invalidRow = row(
            rowNumber = 0,
            data = ProductOrOptionData(
                status = ProductOrOptionStatus.PUBLISHED,
                invalidOptionalCells = listOf(invalidProductType, invalidCountry),
            ),
        )

        applyFallback(listOf(invalidRow))

        assertThat(logger.rowWarningMessages).containsExactly(
            invalidRow to CONVERSION_MESSAGE,
            invalidRow to CONVERSION_COUNTRY_MESSAGE,
        )
    }

    @Test
    fun `leaves rows untouched when no cell was dropped`() {
        val publishedRow = row(rowNumber = 0, data = ProductOrOptionData(status = ProductOrOptionStatus.PUBLISHED))

        applyFallback(listOf(publishedRow))

        assertThat(publishedRow.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(logger.rowWarningMessages).isEmpty()
    }

    @Test
    fun `invalid value warning carries the draft code and the dropped column identifier`() {
        val warning = BulkImportDraftIssueNotes.invalidValueWarning(
            stringTranslator,
            CONVERSION_INVALID_VALUE,
            invalidProductType,
        )

        with(warning) {
            assertThat(localizedMessage).isEqualTo(CONVERSION_MESSAGE)
            assertThat(code).isEqualTo(DRAFT_INVALID_VALUE)
            assertThat(columnIdentifier).isEqualTo(PRODUCT_TYPE.toString())
        }
    }

    @Test
    fun `too-long sku warning uses the too-long code and copy`() {
        val invalidRow = row(
            rowNumber = 0,
            data = ProductOrOptionData(
                status = ProductOrOptionStatus.PUBLISHED,
                invalidOptionalCells = listOf(longSku),
            ),
        )

        applyFallback(listOf(invalidRow))

        assertThat(invalidRow.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(logger.rowWarningMessages).containsExactly(invalidRow to CONVERSION_TOO_LONG_MESSAGE)
        with(BulkImportDraftIssueNotes.invalidValueWarning(stringTranslator, CONVERSION_VALUE_TOO_LONG, longSku)) {
            assertThat(code).isEqualTo(DRAFT_VALUE_TOO_LONG)
            assertThat(columnIdentifier).isEqualTo(SKU.toString())
        }
    }

    private fun applyFallback(rows: List<ProductOrOptionDataRow>) {
        resolver.markAsDraftIfNeeded(rows)
        resolver.logWarnings(rows, logger)
    }

    private fun row(rowNumber: Int, data: ProductOrOptionData): ProductOrOptionDataRow {
        return ProductOrOptionDataRow(rowNumber = rowNumber, productOrOptionData = data, rowGroupHasErrors = false)
    }
}
