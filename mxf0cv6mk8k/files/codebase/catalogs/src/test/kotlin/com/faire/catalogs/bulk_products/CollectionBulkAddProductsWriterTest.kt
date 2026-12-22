package com.faire.catalogs.bulk_products

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.bulk_products.collection_bulk_add_products.service.CollectionBulkAddProductsWriter
import com.faire.catalogs.bulk_products.collection_bulk_add_products.service.CollectionBulkAddSheetBuilder
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.BulkUploaderSheetNames
import com.faire.catalogs.bulk_products.service.ExportProductFilters
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireCache
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.TaxonomyType
import io.mockk.every
import io.mockk.mockk
import org.apache.poi.ss.usermodel.DataFormatter
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val INSTRUCTIONS_SHEET_NAME = "Instructions"
private const val PRODUCTS_SHEET_NAME = "Products"
private const val TEMPLATE_SHEET_NAME = "Template"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class CollectionBulkAddProductsWriterTest {

    private val brandToken: Token<BRAND> = Token.generate()
    private val productToken: Token<PRODUCT> = Token.generate()

    private val transactor: Transactor = mockk(relaxed = true)
    private val wireCache: WireCache = mockk(relaxed = true)
    private val stringTranslator: StringTranslator = mockk(relaxed = true)
    private val sheetNames: BulkUploaderSheetNames = mockk {
        every { instructions() } returns INSTRUCTIONS_SHEET_NAME
        every { products() } returns PRODUCTS_SHEET_NAME
    }
    private val bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings = mockk {
        every { getTabName(any(), any()) } returns TEMPLATE_SHEET_NAME
    }
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider = mockk {
        every { getDefaultLocaleKey(brandToken) } returns LocaleKey.ENGLISH
    }

    @Test
    fun `writes the instructions, products and template sheets with a row for the for-sale product`() {
        val product = Product(
            token = productToken.id,
            taxonomyType = TaxonomyType(name = "Candles"),
            options = listOf(
                ProductOption(
                    brandCode = "SKU-1",
                    lifecycleState = Product.LifecycleState.PUBLISHED,
                    state = Product.State.FOR_SALE,
                ),
            ),
        )
        every { transactor.callReplicaReadOnly<Any>(any()) } returnsMany listOf(
            listOf(productToken to "Candle"),
            mapOf(productToken to listOf("Gifts")),
            listOf<Pair<Token<PRODUCT>, String>>(),
        )
        every {
            wireCache.getEntitiesBatchedToken(
                any(),
                DbCatalogProduct::class.java,
                Product.ADAPTER,
                any<Iterable<Token<PRODUCT>>>(),
                any(),
            )
        } returns mapOf(productToken to product)

        val bytes = buildWriter().writePartition(
            exportFilters = ExportProductFilters(brandToken = brandToken, currentTimeInMillis = 0L),
            partition = mockk(),
        )

        XSSFWorkbook(bytes.inputStream()).use { workbook ->
            assertThat(workbook.map { it.sheetName })
                .containsExactly(INSTRUCTIONS_SHEET_NAME, PRODUCTS_SHEET_NAME, TEMPLATE_SHEET_NAME)
            val row = workbook.getSheet(PRODUCTS_SHEET_NAME).getRow(2)
            assertThat((0..3).map { DataFormatter().formatCellValue(row.getCell(it)) })
                .containsExactly("SKU-1", "Candle", "Candles", "Gifts")
        }
    }

    private fun buildWriter(): CollectionBulkAddProductsWriter = CollectionBulkAddProductsWriter(
        transactor = transactor,
        wireCache = wireCache,
        stringTranslator = stringTranslator,
        sheetNames = sheetNames,
        bulkProductInventoryCountSourceResolver = mockk(relaxed = true),
        sheetBuilder = CollectionBulkAddSheetBuilder(
            stringTranslator = stringTranslator,
            bulkUploaderLocalizedStrings = bulkUploaderLocalizedStrings,
            sheetNames = sheetNames,
        ),
        brandCatalogLocaleKeyProvider = brandCatalogLocaleKeyProvider,
    )
}
