package com.faire.catalogs.bulk_products

import com.faire.api.isBadRequest
import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.COLLECTION_BULK_ADD_PRODUCTS_FILE_MAX_ROWS
import com.faire.catalogs.bulk_products.bulk_add_products_match.service.BulkAddProductsRowReader
import com.faire.catalogs.bulk_products.bulk_add_products_match.service.BulkAddRow
import com.faire.catalogs.bulk_products.collection_bulk_add_products.service.CollectionBulkAddProductsColumnIdentifier
import com.faire.catalogs.bulk_products.collection_bulk_add_products.service.CollectionBulkAddSheetBuilder
import com.faire.catalogs.bulk_products.service.BulkUploaderSheetNames
import com.faire.catalogs.bulk_products.service.ImportResultColumnIdentifier
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.NoopStringTranslator
import com.faire.proto.data.MatchProductBasedCollectionBulkAddResponse.IdentifierType
import com.faire.settings.LocalizationSetting
import com.faire.settings.Settings
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.cells.UnvalidatedCell
import com.faire.xlsx.readers.ReadResult
import com.faire.xlsx.readers.SheetResult
import com.faire.xlsx.readers.XlsxReader
import com.faire.xlsx.rows.UnvalidatedRow
import com.faire.xlsx.sheets.UnvalidatedSheet
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream

private const val TEMPLATE_SHEET_NAME = "Template"
private const val PRODUCT_SKU = "SKU-123"
private const val PRODUCT_NAME = "Ceramic vase"

@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class BulkAddProductsRowReaderTest {
    private val brandToken = Token.generate<BRAND>()
    private val inputStream = ByteArrayInputStream(byteArrayOf())
    private val xlsxReader = mockk<XlsxReader>()
    private val reader = BulkAddProductsRowReader(
        stringTranslator = NoopStringTranslator(),
        xlsxReader = xlsxReader,
        settings = mockk<Settings> {
            every { get(COLLECTION_BULK_ADD_PRODUCTS_FILE_MAX_ROWS) } returns 2
            every { get(LocalizationSetting.SUPPORTED_LOCALES) } returns setOf(LocaleKey.ENGLISH)
        },
        brandCatalogLocaleKeyProvider = mockk<BrandCatalogLocaleKeyProvider> {
            every { getDefaultLocaleKey(brandToken) } returns LocaleKey.ENGLISH
        },
        sheetBuilder = mockk<CollectionBulkAddSheetBuilder> {
            every { templateSheetName(LocaleKey.ENGLISH) } returns TEMPLATE_SHEET_NAME
        },
        sheetNames = mockk<BulkUploaderSheetNames>(),
    )

    @Test
    fun `skips instructions between product rows without counting them toward the row limit`() {
        stubTemplateRows(
            listOf(
                listOf(PRODUCT_SKU, "", ""),
                listOf("Optional", "Mandatory", "Previous import issue"),
                listOf("", PRODUCT_NAME, ""),
            ),
        )

        assertThat(reader.readFile(brandToken, inputStream)).containsExactly(
            BulkAddRow(identifier = PRODUCT_SKU, identifierType = IdentifierType.SKU, sku = PRODUCT_SKU),
            BulkAddRow(identifier = PRODUCT_NAME, identifierType = IdentifierType.PRODUCT_NAME, productName = PRODUCT_NAME),
        )
    }

    @Test
    fun `rejects a template with only instructions below the identifier row`() {
        stubTemplateRows(listOf(listOf("Optional", "Mandatory", "")))

        assertThatThrownBy { reader.readFile(brandToken, inputStream) }
            .isBadRequest("product_based_collections.bulk_add_match.errors.no_product_rows:$TEMPLATE_SHEET_NAME")
    }

    private fun stubTemplateRows(data: List<List<String>>) {
        val templateRows = listOf(
            listOf("SKU", "Product name", "Import issues"),
            listOf(
                CollectionBulkAddProductsColumnIdentifier.SKU.value,
                CollectionBulkAddProductsColumnIdentifier.PRODUCT_NAME.value,
                ImportResultColumnIdentifier.ISSUES.value,
            ),
        ) + data
        val rows = templateRows.mapIndexed { rowIndex, values ->
            UnvalidatedRow(
                rowNumber = rowIndex + 1,
                cells = values.mapIndexed { columnIndex, value ->
                    UnvalidatedCell(columnIndex = columnIndex, type = CellType.String, value = value)
                },
            )
        }
        val sheet = UnvalidatedSheet(name = TEMPLATE_SHEET_NAME, rows = rows)
        every { xlsxReader.readSheetsFromInputStream(inputStream) } returns ReadResult.Success(listOf(SheetResult.Success(sheet)))
    }
}
