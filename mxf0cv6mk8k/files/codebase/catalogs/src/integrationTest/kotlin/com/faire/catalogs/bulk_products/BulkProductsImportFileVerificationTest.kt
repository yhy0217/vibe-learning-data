package com.faire.catalogs.bulk_products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MIN_ORDER_QUANTITY_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_IMAGES
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STATUS_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.endpoint.BrandBulkProductImportRunsAction
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BulkProductImportRun.ImportStatus.PENDING
import com.faire.taxonomy.DefaultTaxonomyTypeTestUtil
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.xssf.usermodel.XSSFSheet
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BLANKET = "Blanket"
private const val BATMAN_CAPE = "Batman Cape"
private const val EXTERNAL_FILE_FORMULA = "'/Users/james/Downloads/[prepacks.xlsx]Instructions'!\$B\$27"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductsImportFileVerificationTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var bulkProductsTestBrandUsers: BulkProductsTestBrandUsers

    @Inject
    private lateinit var testBulkProductSheetCreator: TestBulkProductSheetCreator

    @Inject
    private lateinit var bulkImportRunResults: BulkImportRunResults

    @Inject
    private lateinit var bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings

    @Inject
    private lateinit var defaultTaxonomyTypeTestUtil: DefaultTaxonomyTypeTestUtil

    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        defaultTaxonomyTypeTestUtil.getOrCreateTaxonomyTypeByEnglishName(BLANKET)
        brandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser()
    }

    @Test
    @RunJobs
    fun `upload succeeds when only mandatory columns are present`() {
        val result = bulkImportRunResults.submit(
            brandUser,
            listOf(
                mapOf(
                    PRODUCT_NAME to "TestLimits-no-optional",
                    PRODUCT_TYPE to BLANKET,
                    PRODUCT_DESCRIPTION to "Upload should succeed when optional columns are missing",
                    USD_PRICE_WHOLESALE to "5",
                    USD_PRICE_RETAIL to "10",
                    CASE_QUANTITY to "3",
                    MIN_ORDER_QUANTITY_TYPE to "Case Pack",
                    MINIMUM_ORDER_QUANTITY to "6",
                    PRODUCT_IMAGES to "white",
                ),
            ),
            imageNames = listOf("white"),
        )

        result.assertOverview(productsCreatedCount = 1L)
    }

    @Test
    @RunJobs
    fun `import run document can be changed before the run is submitted`() {
        val runToken = testBulkProductSheetCreator.createImportRunWithProducts(brandUser, listOf())
        val originalDownloadUrl = spreadsheetDownloadUrl(runToken)
        val robeSheet = testBulkProductSheetCreator.productSheetBytes(
            brandUser,
            listOf(
                mapOf(
                    STATUS_V2 to "Draft",
                    PRODUCT_NAME to "Baby Yoda Robe",
                    PRODUCT_TYPE to BLANKET,
                    PRODUCT_DESCRIPTION to "Has furry collar",
                    CASE_QUANTITY to "6",
                    MINIMUM_ORDER_QUANTITY to "18",
                    MIN_ORDER_QUANTITY_TYPE to "Case Pack",
                ),
            ),
        )

        val updatedRun = testBulkProductSheetCreator.updateImportRun(brandUser, runToken, robeSheet)

        assertThat(updatedRun.status).isEqualTo(PENDING)
        assertThat(spreadsheetDownloadUrl(runToken)).contains("faire-products.xlsx").isNotEqualTo(originalDownloadUrl)
        testBulkProductSheetCreator.submitImportRun(brandUser, runToken)
        bulkImportRunResults.load(brandUser.getBrandToken(), runToken)
            .assertOverview(productsDraftCreatedCount = 1L, productsWithWarningsCount = 1L)
    }

    @Test
    @RunJobs
    fun `entire chunk fails when a row within it has a parsing error`() {
        val baseProductValues = mapOf(
            PRODUCT_NAME to BATMAN_CAPE,
            STATUS_V2 to "Draft",
            PRODUCT_TYPE to BLANKET,
            MIN_ORDER_QUANTITY_TYPE to "Case Pack",
            OPTION_1_NAME to "Size",
        )

        val result = bulkImportRunResults.submit(
            brandUser,
            listOf(
                baseProductValues + (OPTION_1_VALUE to "S"),
                baseProductValues + mapOf(OPTION_1_VALUE to "M", MINIMUM_ORDER_QUANTITY to "Random"),
                baseProductValues + mapOf(OPTION_1_VALUE to "L", CASE_QUANTITY to "Random"),
            ),
        )

        result.assertOverview(productsWithErrorsCount = 1L)
        assertThat(result.englishMessagesByProductName().getValue(BATMAN_CAPE)).containsExactlyInAnyOrder(
            "We skipped this row because another row for the same product (row 5) has an error. Fix row 5, then upload again.",
            notANumberMessage(value = "Random", column = "Minimum Order Quantity"),
            notANumberMessage(value = "Random", column = "Case Size"),
        )
    }

    @Test
    @RunJobs
    fun `parsing errors on non product sheets are ignored`() {
        val file = validFileEditedWith { workbook -> workbook.createSheet("Bad").addExternalFileFormulaCell() }

        bulkImportRunResults.submitSpreadsheet(brandUser, file)
            .assertOverview(productsDraftCreatedCount = 1L, productsWithWarningsCount = 1L)
    }

    @Test
    @RunJobs
    fun `parsing error in the product sheet invalidates the file`() {
        val productSheetName = testBulkProductSheetCreator.withBrandScope(brandUser.getBrandToken()) {
            bulkUploaderLocalizedStrings.getProducts()
        }
        val file = validFileEditedWith { workbook -> workbook.getSheet(productSheetName).addExternalFileFormulaCell() }

        val result = bulkImportRunResults.submitSpreadsheet(brandUser, file)

        result.assertOverview(fileIsInvalid = true)
        assertThat(result.runLogs.map { it.englishStatusMessage }).containsExactly(
            "We couldn’t read the value in cell A5. Replace it with a plain value, without formulas or errors like #N/A, and upload " +
                "your file again.",
        )
    }

    private fun spreadsheetDownloadUrl(runToken: Token<BULK_PRODUCT_IMPORT_RUN>): String? {
        return brandUser.action<BrandBulkProductImportRunsAction>()
            .getBulkProductImportRunDetails(brandUser.brandToken, runToken.id)
            .runDetails!!
            .spreadsheetDownloadUrl
    }

    private fun validFileEditedWith(edit: (XSSFWorkbook) -> Unit): ByteArray {
        val validFile = testBulkProductSheetCreator.productSheetBytes(
            brandUser,
            listOf(mapOf(PRODUCT_NAME to BATMAN_CAPE, STATUS_V2 to "Draft", PRODUCT_TYPE to BLANKET)),
        )
        return testBulkProductSheetCreator.editWorkbook(validFile, edit)
    }

    private fun XSSFSheet.addExternalFileFormulaCell() {
        createRow(4).createCell(0, CellType.FORMULA).cellFormula = EXTERNAL_FILE_FORMULA
    }

    private fun notANumberMessage(value: String, column: String): String {
        return "“$value” isn’t a number, so we can’t use it in $column. " +
            "Enter numbers only, without units or symbols."
    }
}
