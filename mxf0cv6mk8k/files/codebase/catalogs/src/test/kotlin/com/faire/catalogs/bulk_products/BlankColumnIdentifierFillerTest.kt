package com.faire.catalogs.bulk_products

import com.faire.api.ApiException
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ALCOHOL_BY_VOLUME_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CARE_INSTRUCTIONS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CLEAN_PRODUCT_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.COLOR
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CONTINUE_SELLING_OUT_OF_STOCK
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GTIN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MATERIAL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TYPE
import com.faire.catalogs.bulk_products.service.BlankColumnIdentifierFiller
import com.faire.catalogs.bulk_products.service.BrandBulkProductsColumnSetGenerator
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.cells.UnvalidatedCell
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.rows.UnvalidatedRow
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val CONTINUE_SELLING_HEADER = "Continue selling when out of stock"
private const val CONTINUE_SELLING_FBF_HEADER = "Continue selling when out of stock and fulfill yourself"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BlankColumnIdentifierFillerTest {
    private val headerTextByIdentifier = mapOf(
        PRODUCT_NAME to "Product Name (English)",
        GTIN to "GTIN",
        PRODUCT_TYPE to "Product Type",
        CLEAN_PRODUCT_TYPE to "Product Type",
        COLOR to "Color",
        MATERIAL to "Material",
        CONTINUE_SELLING_OUT_OF_STOCK to CONTINUE_SELLING_FBF_HEADER,
    )

    private val columnSetGenerator = mockk<BrandBulkProductsColumnSetGenerator> {
        every { generateForImporting(any()) } answers {
            val identifier = ProductColumnIdentifier.from(firstArg<List<String>>().single())
            val headerText = headerTextByIdentifier[identifier]
            if (identifier == null || headerText == null) listOf() else listOf(columnDefinition(identifier, headerText))
        }
        every { generateForImporting(listOf(ALCOHOL_BY_VOLUME_V2.value)) } throws
            IllegalStateException("Cannot render ALCOHOL_BY_VOLUME_V2 column")
        every { generateForImporting(listOf(CARE_INSTRUCTIONS.value)) } throws
            ApiException.notFound(message = "Could not load taxonomy attributes")
    }

    private val stringTranslator = mockk<StringTranslator> {
        every { this@mockk.get("xlsx_bulk_uploader.continue_selling_header") } returns CONTINUE_SELLING_HEADER
        every {
            this@mockk.get("xlsx_bulk_uploader.continue_selling_header_fulfilled_by_faire")
        } returns CONTINUE_SELLING_FBF_HEADER
    }

    private val filler = BlankColumnIdentifierFiller(
        columnSetGeneratorProvider = mockk { every { get(BULK_UPLOADER) } returns columnSetGenerator },
        attributeTokenLookupProvider = mockk {
            every { getMapping() } returns mapOf(
                COLOR to Token.generate(),
                ALCOHOL_BY_VOLUME_V2 to Token.generate(),
                CARE_INSTRUCTIONS to Token.generate(),
            )
        },
        stringTranslator = stringTranslator,
    )

    @Test
    fun `blank identifier is still filled when a mapped attribute column cannot load its taxonomy attribute`() {
        val filledRow = filler.fillFromHeaders(
            importType = BULK_UPLOADER,
            rowsAboveIdentifierRow = listOf(row(1, "Product Name (English)", "GTIN")),
            identifierRow = row(3, PRODUCT_NAME.value, ""),
        )

        assertThat(filledRow.cells.map { it.value }).containsExactly(PRODUCT_NAME.value, GTIN.value)
        verify(exactly = 1) { columnSetGenerator.generateForImporting(listOf(CARE_INSTRUCTIONS.value)) }
    }

    @Test
    fun `blank identifier under a mapped attribute header is filled while unmapped attribute columns are never built`() {
        val filledRow = filler.fillFromHeaders(
            importType = BULK_UPLOADER,
            rowsAboveIdentifierRow = listOf(row(1, "Product Name (English)", "Color", "Material")),
            identifierRow = row(3, PRODUCT_NAME.value, "", ""),
        )

        assertThat(filledRow.cells.map { it.value }).containsExactly(PRODUCT_NAME.value, COLOR.value, "")
        verify(exactly = 0) { columnSetGenerator.generateForImporting(listOf(MATERIAL.value)) }
    }

    @Test
    fun `blank identifier under a header that matches one column is filled from the header`() {
        val filledRow = filler.fillFromHeaders(
            importType = BULK_UPLOADER,
            rowsAboveIdentifierRow = listOf(row(1, "Product Name (English)", "GTIN")),
            identifierRow = row(3, PRODUCT_NAME.value, ""),
        )

        assertThat(filledRow.cells.map { it.value }).containsExactly(PRODUCT_NAME.value, GTIN.value)
    }

    @Test
    fun `blank identifier is filled from the row that holds the column names when it is not the first row`() {
        val filledRow = filler.fillFromHeaders(
            importType = BULK_UPLOADER,
            rowsAboveIdentifierRow = listOf(
                row(1, "Required", "Optional"),
                row(2, "Product Name (English)", "GTIN"),
                row(3, "The product's name", "The barcode"),
            ),
            identifierRow = row(5, PRODUCT_NAME.value, ""),
        )

        assertThat(filledRow.cells.map { it.value }).containsExactly(PRODUCT_NAME.value, GTIN.value)
    }

    @Test
    fun `blank identifier stays blank when its header matches no column or more than one`() {
        val filledRow = filler.fillFromHeaders(
            importType = BULK_UPLOADER,
            rowsAboveIdentifierRow = listOf(row(1, "Product Name (English)", "Product Type", "Not a Faire column")),
            identifierRow = row(3, PRODUCT_NAME.value, "", ""),
        )

        assertThat(filledRow.cells.map { it.value }).containsExactly(PRODUCT_NAME.value, "", "")
    }

    @Test
    fun `blank identifier under the old continue selling header is filled for a fulfilled by faire brand`() {
        val filledRow = filler.fillFromHeaders(
            importType = BULK_UPLOADER,
            rowsAboveIdentifierRow = listOf(row(1, "Product Name (English)", CONTINUE_SELLING_HEADER)),
            identifierRow = row(3, PRODUCT_NAME.value, ""),
        )

        assertThat(filledRow.cells.map { it.value })
            .containsExactly(PRODUCT_NAME.value, CONTINUE_SELLING_OUT_OF_STOCK.value)
    }

    @Test
    fun `blank identifier under the fulfilled by faire continue selling header is filled for other brands`() {
        every { columnSetGenerator.generateForImporting(listOf(CONTINUE_SELLING_OUT_OF_STOCK.value)) } returns
            listOf(columnDefinition(CONTINUE_SELLING_OUT_OF_STOCK, CONTINUE_SELLING_HEADER))

        val filledRow = filler.fillFromHeaders(
            importType = BULK_UPLOADER,
            rowsAboveIdentifierRow = listOf(row(1, "Product Name (English)", CONTINUE_SELLING_FBF_HEADER)),
            identifierRow = row(3, PRODUCT_NAME.value, ""),
        )

        assertThat(filledRow.cells.map { it.value })
            .containsExactly(PRODUCT_NAME.value, CONTINUE_SELLING_OUT_OF_STOCK.value)
    }

    @Test
    fun `identifiers under an old continue selling header are kept without matching headers`() {
        val identifierRow = row(3, PRODUCT_NAME.value, CONTINUE_SELLING_OUT_OF_STOCK.value)

        val filledRow = filler.fillFromHeaders(
            importType = BULK_UPLOADER,
            rowsAboveIdentifierRow = listOf(row(1, "Product Name (English)", CONTINUE_SELLING_HEADER)),
            identifierRow = identifierRow,
        )

        assertThat(filledRow).isSameAs(identifierRow)
        verify(exactly = 0) { columnSetGenerator.generateForImporting(any()) }
    }

    private fun columnDefinition(
        identifier: ProductColumnIdentifier,
        headerText: String,
    ): ColumnDefinition<ProductOrOptionData> {
        return mockk {
            every { this@mockk.identifier } returns identifier
            every { displayName } returns headerText
        }
    }

    private fun row(rowNumber: Int, vararg values: String): UnvalidatedRow {
        return UnvalidatedRow(
            rowNumber = rowNumber,
            cells = values.mapIndexed { index, value ->
                UnvalidatedCell(columnIndex = index, type = CellType.String, value = value)
            },
        )
    }
}
