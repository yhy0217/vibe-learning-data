package com.faire.catalogs.bulk_products

import com.faire.api.isNotFound
import com.faire.api.isSessionException
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.collection_bulk_add_products.service.CollectionBulkAddSheetBuilder
import com.faire.catalogs.bulk_products.endpoint.ProductBasedCollectionBulkAddTemplateAction
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.product.ProductBuilder
import com.faire.product_based_collections.ProductBasedCollectionSettings.ENABLE_BULK_ADD_PRODUCTS_TO_COLLECTIONS_261117
import com.faire.settings.SettingsMutator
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
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val INSTRUCTIONS_SHEET_INDEX = 0
private const val TEMPLATE_SHEET_INDEX = 1

@MiskTest(startService = true)
@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class ProductBasedCollectionBulkAddTemplateActionTest {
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
    private lateinit var sheetBuilder: CollectionBulkAddSheetBuilder

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `downloads the instructions and template sheets without the catalog`() {
        productBuilderProvider.get()
            .setName("Lavender Candle")
            .setBrandCode("LAV-1")
            .build(brand)

        val response = brandUser.action<ProductBasedCollectionBulkAddTemplateAction>()
            .downloadBulkAddTemplate(brand.token.id)

        assertThat(response.headers["Content-Disposition"])
            .isEqualTo("attachment; filename=\"faire-products-template.xlsx\"")
        val bytes = response.bytes()
        assertThat(bytes.sheetNames()).containsExactly("Instructions", "Template")
        assertThat(bytes.sheetRows(INSTRUCTIONS_SHEET_INDEX)).containsExactly(
            listOf("1. Add your SKUs or product names to the Template sheet, one product per row."),
            listOf("2. Save the file, then upload it. Only the Template sheet is read."),
        )
        assertThat(bytes.sheetRows(TEMPLATE_SHEET_INDEX)).containsExactly(
            listOf("SKU", "Product name"),
            listOf("sku", "product_name"),
        )
    }

    @Test
    fun `names the template sheet in the brand's catalog language`() {
        val frenchBrand = brandBuilderProvider.get().build(catalogLocaleKey = FRENCH)
        val frenchTemplateSheetName = sheetBuilder.templateSheetName(FRENCH)

        val bytes = brandUserTesterFactory.signUp(frenchBrand)
            .action<ProductBasedCollectionBulkAddTemplateAction>()
            .downloadBulkAddTemplate(frenchBrand.token.id)
            .bytes()

        assertThat(bytes.sheetNames()).containsExactly("Instructions", frenchTemplateSheetName)
        assertThat(bytes.sheetRows(INSTRUCTIONS_SHEET_INDEX).last())
            .containsExactly("2. Save the file, then upload it. Only the $frenchTemplateSheetName sheet is read.")
    }

    @Test
    fun `rejects a user of another brand`() {
        val otherBrand = brandBuilderProvider.get().build()

        assertThatThrownBy {
            brandUser.action<ProductBasedCollectionBulkAddTemplateAction>()
                .downloadBulkAddTemplate(otherBrand.token.id)
        }.isSessionException()
    }

    @Test
    fun `returns not found when the setting is off`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_ADD_PRODUCTS_TO_COLLECTIONS_261117, false)

        assertThatThrownBy {
            brandUser.action<ProductBasedCollectionBulkAddTemplateAction>().downloadBulkAddTemplate(brand.token.id)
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
