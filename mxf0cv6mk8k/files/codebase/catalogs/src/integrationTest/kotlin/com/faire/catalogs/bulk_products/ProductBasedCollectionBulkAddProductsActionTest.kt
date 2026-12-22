package com.faire.catalogs.bulk_products

import com.faire.api.isNotFound
import com.faire.api.isSessionException
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.collection_bulk_add_products.service.CollectionBulkAddProductsExport
import com.faire.catalogs.bulk_products.collection_bulk_add_products.service.CollectionBulkAddProductsWriter
import com.faire.catalogs.bulk_products.endpoint.ProductBasedCollectionBulkAddProductsAction
import com.faire.catalogs.products.createBrandProductTag
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.product.ProductBuilder
import com.faire.product_based_collections.ProductBasedCollectionSettings.ENABLE_BULK_ADD_PRODUCTS_TO_COLLECTIONS_261117
import com.faire.proto.data.CreateBrandProductTagRequest
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.NOT_FOR_SALE
import com.faire.proto.data.ProductVariation
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Response
import misk.web.ResponseBody
import okio.Buffer
import org.apache.poi.ss.usermodel.DataFormatter
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val HEADER = listOf("SKU", "Product name", "Product type (read only)", "Tags (read only)")
private val IDENTIFIER_ROW = listOf("sku", "product_name", "product_type", "tags")
private const val INSTRUCTIONS_SHEET_INDEX = 0
private const val PRODUCTS_SHEET_INDEX = 1
private const val TEMPLATE_SHEET_INDEX = 2

@MiskTest(startService = true)
@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class ProductBasedCollectionBulkAddProductsActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var collectionBulkAddProductsWriter: CollectionBulkAddProductsWriter

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `downloads a row for each published for-sale product`() {
        val candle = productBuilderProvider.get()
            .setName("Lavender Candle")
            .setTaxonomyType("Candles")
            .addProductOption(listOf(ProductVariation("Size", "Small")), "LAV-S") {
                lifecycleState(UNPUBLISHED)
                state(NOT_FOR_SALE)
            }
            .addProductOption(listOf(ProductVariation("Size", "Large")), "LAV-L") {
                lifecycleState(PUBLISHED)
                state(FOR_SALE)
            }
            .build(brand)
        brandUser.createBrandProductTag(
            productToken = candle.token!!.toToken(),
            createBrandProductTagRequest = CreateBrandProductTagRequest(tagNames = listOf("Spring", "Bestseller")),
        )
        productBuilderProvider.get()
            .setName("Mug, large")
            .setTaxonomyType("Mugs")
            .setBrandCode("MUG-1")
            .build(brand)
        productBuilderProvider.get()
            .setName("Draft Candle")
            .setBrandCode("DRAFT-1")
            .setLifecycleState(DRAFT)
            .build(brand)
        clock.setNow(DateTime(2026, 11, 27, 12, 0, DateTimeZone.UTC))

        val response = brandUser.action<ProductBasedCollectionBulkAddProductsAction>()
            .downloadBulkAddProducts(brand.token.id)

        assertThat(response.headers["Content-Disposition"])
            .isEqualTo("attachment; filename=\"faire-products-2026-11-27.xlsx\"")
        val rows = response.bytes().sheetRows(PRODUCTS_SHEET_INDEX)
        assertThat(rows.take(2)).containsExactly(HEADER, IDENTIFIER_ROW)
        assertThat(rows.drop(2)).containsExactly(
            listOf("LAV-L", "Lavender Candle", "Candles", "Bestseller; Spring"),
            listOf("MUG-1", "Mug, large", "Mugs", ""),
        )
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `writes the stored product name when the request locale is another language`() {
        productBuilderProvider.get()
            .setName("Lavender Candle")
            .setBrandCode("LAV-1")
            .build(brand)
        brandUser.setLocale(LocaleKey.FRENCH)

        val response = brandUser.action<ProductBasedCollectionBulkAddProductsAction>()
            .downloadBulkAddProducts(brand.token.id)

        assertThat(response.bytes().sheetRows(PRODUCTS_SHEET_INDEX).drop(2).map { it[1] }).containsExactly("Lavender Candle")
    }

    @Test
    fun `writes the instructions, products and template sheets`() {
        val bytes = brandUser.action<ProductBasedCollectionBulkAddProductsAction>()
            .downloadBulkAddProducts(brand.token.id)
            .bytes()

        assertThat(bytes.sheetNames()).containsExactly("Instructions", "Products", "Template")
        assertThat(bytes.sheetRows(INSTRUCTIONS_SHEET_INDEX)).containsExactly(
            listOf("1. Find the products you want to add on the Products sheet."),
            listOf("2. Copy their SKUs or product names into the Template sheet, one product per row."),
            listOf("3. Save the file, then upload it. Only the Template sheet is read."),
        )
        assertThat(bytes.sheetRows(TEMPLATE_SHEET_INDEX)).containsExactly(
            listOf("SKU", "Product name"),
            listOf("sku", "product_name"),
        )
    }

    @Test
    fun `writes every row up to the row limit across batches sorted by name`() {
        listOf("Candle C", "Candle A", "Candle B").forEach { name ->
            productBuilderProvider.get()
                .setName(name)
                .setTaxonomyType("Candles")
                .setBrandCode("SKU-$name")
                .build(brand)
        }

        val export = collectionBulkAddProductsWriter.write(brand.token, maxRows = 3, batchSize = 1)

        assertThat((export as CollectionBulkAddProductsExport.Generated).bytes.sheetRows(PRODUCTS_SHEET_INDEX)).containsExactly(
            HEADER,
            IDENTIFIER_ROW,
            listOf("SKU-Candle A", "Candle A", "Candles", ""),
            listOf("SKU-Candle B", "Candle B", "Candles", ""),
            listOf("SKU-Candle C", "Candle C", "Candles", ""),
        )
    }

    @Test
    fun `returns too large when the brand has more products than the row limit`() {
        repeat(3) { index ->
            productBuilderProvider.get()
                .setName("Candle $index")
                .setBrandCode("CANDLE-$index")
                .build(brand)
        }

        val export = collectionBulkAddProductsWriter.write(brand.token, maxRows = 2)

        assertThat(export).isEqualTo(CollectionBulkAddProductsExport.TooLarge)
    }

    @Test
    fun `writes products with the same name newest first`() {
        clock.setNow(DateTime(2026, 11, 27, 12, 0, DateTimeZone.UTC))
        productBuilderProvider.get()
            .setName("Candle")
            .setBrandCode("OLDER")
            .build(brand)
        clock.setNow(DateTime(2026, 11, 28, 12, 0, DateTimeZone.UTC))
        productBuilderProvider.get()
            .setName("Candle")
            .setBrandCode("NEWER")
            .build(brand)

        val response = brandUser.action<ProductBasedCollectionBulkAddProductsAction>()
            .downloadBulkAddProducts(brand.token.id)

        assertThat(response.bytes().sheetRows(PRODUCTS_SHEET_INDEX).drop(2).map { it.first() }).containsExactly("NEWER", "OLDER")
    }

    @Test
    fun `rejects a user of another brand`() {
        val otherBrand = brandBuilderProvider.get().build()

        assertThatThrownBy {
            brandUser.action<ProductBasedCollectionBulkAddProductsAction>()
                .downloadBulkAddProducts(otherBrand.token.id)
        }.isSessionException()
    }

    @Test
    fun `returns not found when the setting is off`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_ADD_PRODUCTS_TO_COLLECTIONS_261117, false)

        assertThatThrownBy {
            brandUser.action<ProductBasedCollectionBulkAddProductsAction>().downloadBulkAddProducts(brand.token.id)
        }.isNotFound()
    }

    private fun Response<ResponseBody>.bytes(): ByteArray {
        val buffer = Buffer()
        body.writeTo(buffer)
        return buffer.readByteArray()
    }

    private fun ByteArray.sheetNames(): List<String> =
        XSSFWorkbook(inputStream()).use { workbook -> workbook.map { it.sheetName } }

    private fun ByteArray.sheetRows(sheetIndex: Int): List<List<String>> =
        XSSFWorkbook(inputStream()).use { workbook ->
            val formatter = DataFormatter()
            workbook.getSheetAt(sheetIndex).map { row ->
                (0 until row.lastCellNum).map { formatter.formatCellValue(row.getCell(it)) }
            }
        }
}
