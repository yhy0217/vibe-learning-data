package com.faire.catalogs.bulk_products

import com.faire.address.Country
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.service.BrandBulkProductsColumnSetGenerator.Companion.PRODUCT_NAME_MAX_LENGTH
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator.Companion.IDENTIFIER_ROW_INDEX
import com.faire.catalogs.bulk_products.service.BulkProductsSheetProductChunker
import com.faire.catalogs.bulk_products.service.NoopSheetLogger
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductSheetParser
import com.faire.catalogs.bulk_products.service.RowChunk
import com.faire.catalogs.bulk_products.service.key
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.inject.ActionScoper
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BulkProductImportRun.ImportType
import com.faire.xlsx.rows.ReadableRow
import com.faire.xlsx.sheets.ReadableSheet
import com.faire.xlsx.sheets.UnvalidatedSheet
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductsSheetProductChunkerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var bulkProductsSheetProductChunker: BulkProductsSheetProductChunker

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var testBulkProductSheetCreator: TestBulkProductSheetCreator

    @Inject
    private lateinit var productSheetParser: ProductSheetParser

    @Inject
    private lateinit var actionScoper: ActionScoper

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        brandToken = brandBuilderProvider.get().setBasedIn(Country.USA).build().token
    }

    @Test
    fun `product token is given preference over product name when chunking`() {
        val unvalidatedSheet = actionScoper.with(mapOf()) {
            getProductSheetWithRows(
                (0..2).map {
                    mapOf(
                        ProductColumnIdentifier.PRODUCT_TOKEN to "random",
                        ProductColumnIdentifier.PRODUCT_NAME to "batmanCape",
                    )
                } + (0..2).map {
                    mapOf(
                        ProductColumnIdentifier.PRODUCT_TOKEN to "random",
                        ProductColumnIdentifier.PRODUCT_NAME to "batmanCape",
                    )
                } + (0..2).map {
                    mapOf(
                        // same value in name column as previous rows but different value in token column
                        ProductColumnIdentifier.PRODUCT_TOKEN to "not random",
                        ProductColumnIdentifier.PRODUCT_NAME to "batmanCape",
                    )
                },
            )
        }

        val identifierRow = unvalidatedSheet.rows.first { row ->
            row.rowNumber == (IDENTIFIER_ROW_INDEX + 1)
        }
        val validatedSheet = getReadableSheet(unvalidatedSheet)
        val validatedChunks = actionScoper.with(mapOf()) {
            bulkProductsSheetProductChunker.getRowChunksFromSheet(
                validatedSheet,
                identifierRow,
            )
        }

        assertChunksContainsRows(
            validatedChunks,
            listOf(
                listOf(1, 2, 3, 4, 5, 6),
                listOf(7, 8, 9),
            ),
        )

        val unvalidatedRowChunk = actionScoper.with(mapOf()) {
            bulkProductsSheetProductChunker.getRowChunksFromSheet(
                ImportType.BULK_UPLOADER,
                unvalidatedSheet,
                identifierRow,
            )
        }

        assertChunksContainsRows(
            unvalidatedRowChunk,
            listOf(
                listOf(1, 2, 3, 4, 5, 6),
                listOf(7, 8, 9),
            ),
        )
    }

    @Test
    fun `rows with missing cells are handled gracefully`() {
        val unvalidatedSheet = actionScoper.with(mapOf()) {
            getProductSheetWithRows(
                (0..2).map {
                    mapOf(
                        ProductColumnIdentifier.PRODUCT_TOKEN to "random",
                        ProductColumnIdentifier.PRODUCT_NAME to "batmanCape",
                    )
                },
            )
        }

        val identifierRow = unvalidatedSheet.rows.first { row ->
            row.rowNumber == (IDENTIFIER_ROW_INDEX + 1)
        }
        val oldValidatedSheet = getReadableSheet(unvalidatedSheet)

        // remove product name cell for last row
        val oldLastRow = oldValidatedSheet.rows.last()
        val newLastRow = ReadableRow(
            cells = oldLastRow.cells - oldLastRow.cells[1],
            rowNumber = oldLastRow.rowNumber,
            key = oldLastRow.key,
        )

        val newValidatedSheet = oldValidatedSheet.copy(rows = oldValidatedSheet.rows - oldLastRow + newLastRow)

        val chunks = actionScoper.with(mapOf()) {
            bulkProductsSheetProductChunker.getRowChunksFromSheet(
                newValidatedSheet,
                identifierRow,
            )
        }

        assertChunksContainsRows(
            chunks,
            listOf(listOf(1, 2, 3)),
        )

        val unvalidatedRowChunk = actionScoper.with(mapOf()) {
            bulkProductsSheetProductChunker.getRowChunksFromSheet(
                ImportType.BULK_UPLOADER,
                unvalidatedSheet,
                identifierRow,
            )
        }

        assertChunksContainsRows(
            unvalidatedRowChunk,
            listOf(listOf(1, 2, 3)),
        )
    }

    @Test
    fun `rows without valid keys are grouped separately`() {
        val unvalidatedSheet = actionScoper.with(mapOf()) {
            getProductSheetWithRows(
                (0..2).map { mapOf(ProductColumnIdentifier.PRODUCT_NAME to "random") }
                    // add invalid rows due to long product name
                    + (0..1).map {
                        mapOf(ProductColumnIdentifier.PRODUCT_NAME to "b".repeat(PRODUCT_NAME_MAX_LENGTH + 1))
                    }
                    // add invalid rows due to blank key columns
                    + (0..1).map { mapOf(ProductColumnIdentifier.PRODUCT_DESCRIPTION to "batmanCape") }
                    + (0..2).map { mapOf(ProductColumnIdentifier.PRODUCT_NAME to "batmanCape") },
            )
        }

        val identifierRow = unvalidatedSheet.rows.first { row ->
            row.rowNumber == (IDENTIFIER_ROW_INDEX + 1)
        }

        val validatedSheet = getReadableSheet(unvalidatedSheet, ImportType.VALIDATION_ONLY)
        val chunks = actionScoper.with(mapOf()) {
            bulkProductsSheetProductChunker.getRowChunksFromSheet(
                validatedSheet,
                identifierRow,
            )
        }

        assertChunksContainsRows(
            chunks,
            listOf(
                listOf(1, 2, 3),
                // rows 4 and 5 are removed while parsing and so do not reach validatedChunks
                listOf(6),
                listOf(7),
                listOf(8, 9, 10),
            ),
        )

        val unvalidatedRowChunk = actionScoper.with(mapOf()) {
            bulkProductsSheetProductChunker.getRowChunksFromSheet(
                ImportType.BULK_UPLOADER,
                unvalidatedSheet,
                identifierRow,
            )
        }

        assertChunksContainsRows(
            unvalidatedRowChunk,
            listOf(
                listOf(1, 2, 3),
                listOf(4),
                listOf(5),
                listOf(6),
                listOf(7),
                listOf(8, 9, 10),
            ),
        )
    }

    @Test
    fun `unvalidated chunker assigns same key to duplicated chunks and assigns null key to chunks without valid key`() {
        val unvalidatedSheet = actionScoper.with(mapOf()) {
            getProductSheetWithRows(
                (0..1).map { mapOf(ProductColumnIdentifier.PRODUCT_TOKEN to "random") }
                    + (0..1).map { mapOf(ProductColumnIdentifier.PRODUCT_NAME to "batmanCape") }
                    // add invalid rows due to blank key columns
                    + (0..1).map { mapOf(ProductColumnIdentifier.PRODUCT_DESCRIPTION to "batmanCape") }
                    + (0..1).map { mapOf(ProductColumnIdentifier.PRODUCT_TOKEN to "random") },
            )
        }

        val identifierRow = unvalidatedSheet.rows.first { row ->
            row.rowNumber == (IDENTIFIER_ROW_INDEX + 1)
        }

        val unvalidatedRowChunk = actionScoper.with(mapOf()) {
            bulkProductsSheetProductChunker.getRowChunksFromSheet(
                ImportType.BULK_UPLOADER,
                unvalidatedSheet,
                identifierRow,
            )
        }
        assertChunksContainsRows(
            unvalidatedRowChunk,
            listOf(
                listOf(1, 2),
                listOf(3, 4),
                listOf(5),
                listOf(6),
                listOf(7, 8),
            ),
        )

        assertThat(unvalidatedRowChunk.first().key).isEqualTo(unvalidatedRowChunk.last().key)
        assertThat(unvalidatedRowChunk[1].key).isNotEqualTo(unvalidatedRowChunk.first().key)

        // check that chunks with no keys has null value for key while others have non null values
        for (i in 2..3) {
            assertThat(unvalidatedRowChunk[i].key).isNull()
        }
    }

    @Test
    fun `unvalidated chunker ignores blank lines`() {
        val unvalidatedSheet = actionScoper.with(mapOf()) {
            getProductSheetWithRows(
                (0..1).map { mapOf(ProductColumnIdentifier.PRODUCT_TOKEN to "random") }
                    + (0..1).map { mapOf() }
                    + (0..1).map { mapOf(ProductColumnIdentifier.PRODUCT_TOKEN to "random") },
            )
        }

        val identifierRow = unvalidatedSheet.rows.first { row ->
            row.rowNumber == (IDENTIFIER_ROW_INDEX + 1)
        }

        val unvalidatedRowChunk = actionScoper.with(mapOf()) {
            bulkProductsSheetProductChunker.getRowChunksFromSheet(
                ImportType.BULK_UPLOADER,
                unvalidatedSheet,
                identifierRow,
            )
        }

        assertChunksContainsRows(
            unvalidatedRowChunk,
            listOf(
                listOf(1, 2, 5, 6),
            ),
        )
    }

    private fun getProductSheetWithRows(productSheetValues: List<Map<ProductColumnIdentifier, Any>>): UnvalidatedSheet {
        return testBulkProductSheetCreator.getProductSheet(productSheetValues)
    }

    private fun getReadableSheet(
        productSheet: UnvalidatedSheet,
        importType: ImportType = ImportType.BULK_UPLOADER,
    ): ReadableSheet<ProductOrOptionData> {
        val identifierRow = productSheet.rows.first { row ->
            row.rowNumber == (IDENTIFIER_ROW_INDEX + 1)
        }
        return testBulkProductSheetCreator.withBrandScope(brandToken) {
            productSheetParser.validateAndParse(
                importType = importType,
                productSheet = productSheet,
                identifierRow = identifierRow,
                logger = NoopSheetLogger,
            ).sheet
        }
    }

    private fun assertChunksContainsRows(chunks: List<RowChunk<*, *>>, rowNumbersList: List<List<Int>>) {
        assertThat(chunks).hasSize(rowNumbersList.size)

        for ((chunk, rowNumbers) in chunks.zip(rowNumbersList)) {
            // product rows start at IDENTIFIER_ROW_INDEX + 1
            assertThat(chunk.rows.map { it.rowNumber - IDENTIFIER_ROW_INDEX - 1 }).containsExactlyElementsOf(rowNumbers)
        }
    }
}
