package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.BulkProductsRowChunkConverter
import com.faire.catalogs.bulk_products.service.CustomLeadTimeBounds
import com.faire.catalogs.bulk_products.service.CustomLeadTimeRange
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ValidatedRowChunk
import com.faire.catalogs.inventory.api.InventoryQuantityReader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Product
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.cells.ReadableCell
import com.faire.xlsx.rows.ReadableRow
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val BLANK_CELL = ""

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductsRowChunkConverterTest {
    // Strict (un-stubbed): fails the test if a regression looks up a product for a non-token value.
    private val transactor = mockk<Transactor>()
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)

    // Recorded via answers (mockk verify/capture are detekt-forbidden) to assert the brand gets a row error.
    private var rowErrorLogged = false
    private val importLogger = mockk<ImportLogger>(relaxed = true) {
        every { logRowErrors(any(), any<BulkImportError>()) } answers { rowErrorLogged = true }
    }

    private val converter = BulkProductsRowChunkConverter(
        wireAdapter = mockk<WireAdapter>(),
        transactor = transactor,
        stringTranslator = stringTranslator,
        productToProductOrOptionDataConverter = mockk {
            every { convertProduct(any(), any()) } answers {
                val product = firstArg<Product>()
                val existingCustomLeadTimeRange = secondArg<CustomLeadTimeBounds?>()
                    ?.let(CustomLeadTimeRange::fromBounds)
                ProductOrOptionData(
                    existingProduct = product,
                    token = product.token,
                    customLeadTimeRange = existingCustomLeadTimeRange,
                    existingCustomLeadTimeRange = existingCustomLeadTimeRange,
                )
            }
        },
        inventoryQuantityReader = mockk<InventoryQuantityReader>(relaxed = true),
        customLeadTimeBoundsFetcher = mockk(),
    )

    private val brandToken = "b_testbrand1".toToken<BRAND>()
    private val productToken = Token.generate<PRODUCT>()

    @Test
    fun `non-token product token value is dropped with a row error and no product lookup`() {
        val result = converter.toProductOrOptionDataRowChunks(
            listOf(singleRowChunk(productTokenValue = "98584.2")),
            brandToken,
            importLogger,
        )

        assertThat(result).isEmpty()
        assertThat(rowErrorLogged).isTrue()
    }

    @Test
    fun `blank product token is kept as a new product with no row error`() {
        val result = converter.toProductOrOptionDataRowChunks(
            listOf(singleRowChunk(productTokenValue = "")),
            brandToken,
            importLogger,
        )

        assertThat(result).hasSize(1)
        assertThat(rowErrorLogged).isFalse()
    }

    @Test
    fun `blank custom lead time cell clears the pre-filled override`() {
        seedExistingProduct(leadTimeRange = CustomLeadTimeRange.EIGHT_TO_TEN_DAYS)

        val data = convertSingleRow(
            singleRowChunk(productTokenValue = productToken.id, customLeadTimeCellValue = BLANK_CELL),
        )

        with(data) {
            assertThat(customLeadTimeRange).isNull()
            assertThat(existingCustomLeadTimeRange).isEqualTo(CustomLeadTimeRange.EIGHT_TO_TEN_DAYS)
        }
    }

    @Test
    fun `existing product without an override is pre-filled with no custom lead time`() {
        seedExistingProduct(leadTimeRange = null)

        val data = convertSingleRow(
            singleRowChunk(productTokenValue = productToken.id, customLeadTimeCellValue = BLANK_CELL),
        )

        with(data) {
            assertThat(customLeadTimeRange).isNull()
            assertThat(existingCustomLeadTimeRange).isNull()
        }
    }

    @Test
    fun `custom lead time cell overrides the pre-filled value`() {
        seedExistingProduct(leadTimeRange = CustomLeadTimeRange.EIGHT_TO_TEN_DAYS)

        val data = convertSingleRow(
            singleRowChunk(
                productTokenValue = productToken.id,
                customLeadTimeCellValue = CustomLeadTimeRange.NINETY_PLUS_DAYS.name,
            ),
        )

        with(data) {
            assertThat(customLeadTimeRange).isEqualTo(CustomLeadTimeRange.NINETY_PLUS_DAYS)
            assertThat(existingCustomLeadTimeRange).isEqualTo(CustomLeadTimeRange.EIGHT_TO_TEN_DAYS)
        }
    }

    @Test
    fun `custom lead time is left unchanged when the column is absent`() {
        seedExistingProduct(leadTimeRange = CustomLeadTimeRange.EIGHT_TO_TEN_DAYS)

        val data = convertSingleRow(singleRowChunk(productTokenValue = productToken.id))

        with(data) {
            assertThat(customLeadTimeRange).isEqualTo(CustomLeadTimeRange.EIGHT_TO_TEN_DAYS)
            assertThat(existingCustomLeadTimeRange).isEqualTo(CustomLeadTimeRange.EIGHT_TO_TEN_DAYS)
        }
    }

    @Test
    fun `an override outside the presets is treated as no custom lead time`() {
        seedExistingProduct(customLeadTime = CustomLeadTimeBounds(lowerBoundDays = 10, upperBoundDays = 20))

        val data = convertSingleRow(singleRowChunk(productTokenValue = productToken.id))

        with(data) {
            assertThat(customLeadTimeRange).isNull()
            assertThat(existingCustomLeadTimeRange).isNull()
        }
    }

    private fun seedExistingProduct(leadTimeRange: CustomLeadTimeRange?) {
        seedExistingProduct(
            customLeadTime = leadTimeRange?.let {
                CustomLeadTimeBounds(
                    lowerBoundDays = it.lowerBoundDays.toLong(),
                    upperBoundDays = it.upperBoundDays.toLong(),
                )
            },
        )
    }

    private fun seedExistingProduct(customLeadTime: CustomLeadTimeBounds?) {
        every {
            transactor.callReplicaReadOnly<
                Triple<Product, CustomLeadTimeBounds?, Map<Token<PRODUCT_OPTION>, InventoryQuantity>>?,
                >(any())
        } returns Triple(Product(token = productToken.id, brandToken = brandToken.id), customLeadTime, mapOf())
    }

    private fun convertSingleRow(validatedRowChunk: ValidatedRowChunk): ProductOrOptionData {
        val chunks = converter.toProductOrOptionDataRowChunks(listOf(validatedRowChunk), brandToken, importLogger)
        return chunks.single().productOrOptionDataRows.single().productOrOptionData
    }

    private fun singleRowChunk(productTokenValue: String, customLeadTimeCellValue: String? = null): ValidatedRowChunk {
        val productTokenCell = ReadableCell<ProductOrOptionData, String>(
            columnIndex = 0,
            type = CellType.String,
            value = productTokenValue,
            decorator = { data, cell -> data.copy(token = cell.value) },
        )
        val customLeadTimeCell = customLeadTimeCellValue?.let { cellValue ->
            ReadableCell<ProductOrOptionData, String>(
                columnIndex = 1,
                type = CellType.String,
                value = cellValue,
                decorator = { data, cell ->
                    data.customLeadTimeRange = CustomLeadTimeRange.entries.firstOrNull { it.name == cell.value }
                    data
                },
            )
        }
        val row = ReadableRow<ProductOrOptionData>(
            rowNumber = 2,
            cells = listOfNotNull<ReadableCell<ProductOrOptionData, out Any?>>(productTokenCell, customLeadTimeCell),
        )
        return ValidatedRowChunk(
            key = productTokenValue,
            keyDisplayName = productTokenValue,
            rows = listOf(row),
        )
    }
}
