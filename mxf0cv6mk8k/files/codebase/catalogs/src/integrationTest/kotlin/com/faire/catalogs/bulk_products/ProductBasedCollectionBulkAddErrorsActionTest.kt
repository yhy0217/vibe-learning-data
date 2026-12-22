package com.faire.catalogs.bulk_products

import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.api.isSessionException
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.bulk_add_products_match.service.BulkAddFailedRow
import com.faire.catalogs.bulk_products.bulk_add_products_match.service.BulkAddProductsErrorFileExporter
import com.faire.catalogs.bulk_products.endpoint.ProductBasedCollectionBulkAddErrorsAction
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product_based_collections.ProductBasedCollectionSettings.ENABLE_BULK_ADD_PRODUCTS_TO_COLLECTIONS_261117
import com.faire.proto.data.MatchProductBasedCollectionBulkAddResponse.RowError.ErrorType.MATCHED_MULTIPLE_PRODUCTS
import com.faire.proto.data.MatchProductBasedCollectionBulkAddResponse.RowError.ErrorType.NO_MATCH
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
private const val ERRORS_SHEET_INDEX = 1
private const val TEMPLATE_SHEET_INDEX = 2

@MiskTest(startService = true)
@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class ProductBasedCollectionBulkAddErrorsActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var bulkAddProductsErrorFileExporter: BulkAddProductsErrorFileExporter

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `downloads a row for each failed file row with its reason`() {
        val errorFileId = bulkAddProductsErrorFileExporter.createErrorFile(
            brandToken = brand.token,
            failedRows = listOf(
                BulkAddFailedRow(sku = "UNK-001", productName = null, error = NO_MATCH),
                BulkAddFailedRow(sku = "DUP-SKU-A", productName = "Tote Bag", error = MATCHED_MULTIPLE_PRODUCTS),
                BulkAddFailedRow(sku = null, productName = "Ceramic Mug", error = NO_MATCH),
            ),
        )

        val response = brandUser.action<ProductBasedCollectionBulkAddErrorsAction>()
            .downloadBulkAddErrorFile(brand.token.id, errorFileId)

        assertThat(response.headers["Content-Disposition"])
            .isEqualTo("attachment; filename=\"faire-products-with-errors.xlsx\"")
        assertThat(response.bytes().sheetRows(ERRORS_SHEET_INDEX)).containsExactly(
            listOf("SKU", "Product name", "Reason"),
            listOf("sku", "product_name", "reason"),
            listOf("UNK-001", "", "Not found"),
            listOf("DUP-SKU-A", "Tote Bag", "Matched more than one product"),
            listOf("", "Ceramic Mug", "Not found"),
        )
    }

    @Test
    fun `writes the instructions, errors and template sheets`() {
        val errorFileId = bulkAddProductsErrorFileExporter.createErrorFile(
            brandToken = brand.token,
            failedRows = listOf(BulkAddFailedRow(sku = "UNK-001", productName = null, error = NO_MATCH)),
        )

        val bytes = brandUser.action<ProductBasedCollectionBulkAddErrorsAction>()
            .downloadBulkAddErrorFile(brand.token.id, errorFileId)
            .bytes()

        assertThat(bytes.sheetNames()).containsExactly("Instructions", "Errors", "Template")
        assertThat(bytes.sheetRows(INSTRUCTIONS_SHEET_INDEX)).containsExactly(
            listOf("1. The rows on the Errors sheet weren’t added. The Reason column says why."),
            listOf("2. Copy the corrected SKUs or product names into the Template sheet, one product per row."),
            listOf("3. Save the file, then upload it. Only the Template sheet is read."),
        )
        assertThat(bytes.sheetRows(TEMPLATE_SHEET_INDEX)).containsExactly(
            listOf("SKU", "Product name"),
            listOf("sku", "product_name"),
        )
    }

    @Test
    fun `returns not found for an error file of another brand`() {
        val otherBrand = brandBuilderProvider.get().build()
        val errorFileId = bulkAddProductsErrorFileExporter.createErrorFile(
            brandToken = otherBrand.token,
            failedRows = listOf(BulkAddFailedRow(sku = "UNK-001", productName = null, error = NO_MATCH)),
        )

        assertThatThrownBy {
            brandUser.action<ProductBasedCollectionBulkAddErrorsAction>()
                .downloadBulkAddErrorFile(brand.token.id, errorFileId)
        }.isNotFound()
    }

    @Test
    fun `rejects a malformed error file id`() {
        assertThatThrownBy {
            brandUser.action<ProductBasedCollectionBulkAddErrorsAction>()
                .downloadBulkAddErrorFile(brand.token.id, "../other-brand/errors")
        }.isBadRequest("Invalid error file id")
    }

    @Test
    fun `rejects a user of another brand`() {
        val otherBrand = brandBuilderProvider.get().build()
        val errorFileId = bulkAddProductsErrorFileExporter.createErrorFile(
            brandToken = otherBrand.token,
            failedRows = listOf(BulkAddFailedRow(sku = "UNK-001", productName = null, error = NO_MATCH)),
        )

        assertThatThrownBy {
            brandUser.action<ProductBasedCollectionBulkAddErrorsAction>()
                .downloadBulkAddErrorFile(otherBrand.token.id, errorFileId)
        }.isSessionException()
    }

    @Test
    fun `returns not found when the setting is off`() {
        val errorFileId = bulkAddProductsErrorFileExporter.createErrorFile(
            brandToken = brand.token,
            failedRows = listOf(BulkAddFailedRow(sku = "UNK-001", productName = null, error = NO_MATCH)),
        )
        settingsMutator.writeSingleValue(ENABLE_BULK_ADD_PRODUCTS_TO_COLLECTIONS_261117, false)

        assertThatThrownBy {
            brandUser.action<ProductBasedCollectionBulkAddErrorsAction>()
                .downloadBulkAddErrorFile(brand.token.id, errorFileId)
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
