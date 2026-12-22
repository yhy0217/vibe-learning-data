package com.faire.catalogs.bulk_products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_WIDTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MIN_ORDER_QUANTITY_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_2_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_2_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_IMAGES
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_ENGLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SELLING_METHOD
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STATUS_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_WHOLESALE
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.asHumanReadableShorthand
import com.faire.proto.data.BulkProductImportIssue.Code.GROUP_REQUIRED_MISSING
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ERROR_INVALID_ROW
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_WARNING
import com.faire.proto.measurements.DistanceUnit.CENTIMETERS
import com.faire.proto.measurements.DistanceUnit.INCHES
import com.faire.proto.measurements.MassUnit.KILOGRAMS
import com.faire.proto.measurements.MassUnit.POUNDS
import com.faire.taxonomy.DefaultTaxonomyTypeTestUtil
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val JEANS = "Jeans"
private const val IMAGE_NAME = "jeans.jpg"
private const val TEST_PRODUCT = "Test product"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductsSellingMethodImportValidationTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var bulkProductsTestBrandUsers: BulkProductsTestBrandUsers

    @Inject
    private lateinit var bulkImportRunResults: BulkImportRunResults

    @Inject
    private lateinit var defaultTaxonomyTypeTestUtil: DefaultTaxonomyTypeTestUtil

    private lateinit var brandUser: BrandUserTester

    private val validBaseProductFields = mapOf(
        PRODUCT_NAME_ENGLISH to TEST_PRODUCT,
        STATUS_V2 to "Published",
        PRODUCT_TYPE to JEANS,
        SELLING_METHOD to "By the item",
        MINIMUM_ORDER_QUANTITY to "1",
        CASE_QUANTITY to "1",
        USD_PRICE_WHOLESALE to "50",
        USD_PRICE_RETAIL to "75",
        PRODUCT_IMAGES to IMAGE_NAME,
    )

    @BeforeEach
    fun setUp() {
        defaultTaxonomyTypeTestUtil.getOrCreateTaxonomyTypeByEnglishName(JEANS)
        brandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser()
    }

    @Test
    @RunJobs
    fun `product without a selling method or MOQ leads to missing mandatory column errors`() {
        val result = submit(listOf(validBaseProductFields + mapOf(SELLING_METHOD to "", MINIMUM_ORDER_QUANTITY to "")))

        assertThat(result.englishMessagesByProductName().getValue(TEST_PRODUCT)).containsExactlyInAnyOrder(
            "Some required information is missing: Selling Method. Fill in these columns and upload your file again.",
            "Some required information is missing: Minimum Order Quantity. Fill in these columns and upload your file again.",
        )
        assertThat(result.entityLogs.flatMap { it.issues }.map { it.columnIdentifier to it.code })
            .containsExactlyInAnyOrder(
                SELLING_METHOD.name to GROUP_REQUIRED_MISSING,
                MINIMUM_ORDER_QUANTITY.name to GROUP_REQUIRED_MISSING,
            )
    }

    @Test
    @RunJobs
    fun `different selling methods across options lead to a data consistency error`() {
        val result = submit(listOf(validBaseProductFields + (SELLING_METHOD to "By the case"), validBaseProductFields))

        result.assertOverview(productsWithErrorsCount = 1L)
        assertThat(result.entityLogs.map { Triple(it.rowNumber, it.status, it.statusMessage) })
            .containsExactlyInAnyOrder(
                Triple(
                    4,
                    ERROR_INVALID_ROW,
                    "Rows for this product have different values in Selling Method. Use the same value on every row for this product.",
                ),
                Triple(
                    5,
                    ERROR_INVALID_ROW,
                    "Rows for this product have different values in Selling Method. Use the same value on every row for this product.",
                ),
            )
    }

    @Test
    @RunJobs
    fun `MOQ without case size for a draft sold by the case leads to a validation error`() {
        val result = submit(
            listOf(
                validBaseProductFields + mapOf(
                    SELLING_METHOD to "By the case",
                    STATUS_V2 to "Draft",
                    MINIMUM_ORDER_QUANTITY to "1",
                    CASE_QUANTITY to "",
                ),
            ),
        )

        assertThat(result.englishMessagesByProductName()).isEqualTo(
            mapOf(TEST_PRODUCT to listOf("Minimum Order Quantity needs a Case Size. Fill in Case Size, or clear Minimum Order Quantity.")),
        )
    }

    @Test
    @RunJobs
    fun `selling by the case with a case size of one shows a conversion warning`() {
        val result = submit(
            listOf(
                validBaseProductFields + mapOf(SELLING_METHOD to "By the case", CASE_QUANTITY to "1"),
                validBaseProductFields + mapOf(
                    PRODUCT_NAME_ENGLISH to "Selling by the item",
                    SELLING_METHOD to "By the item",
                    CASE_QUANTITY to "1",
                ),
            ),
        )

        result.assertOverview(productsCreatedCount = 2L, productsWithWarningsCount = 1L)
        assertThat(result.englishMessagesByProductName(ROW_WARNING).getValue(TEST_PRODUCT))
            .contains("Since you set a case size of 1, we updated your selling method to by the item.")
    }

    @Test
    @RunJobs
    fun `case measurement unit validations are ignored without a selling method column`() {
        val baseFields = withoutSellingMethod()

        val result = submit(
            listOf(
                baseFields + mapOf(CASE_WEIGHT to "3.00", CASE_WEIGHT_UNIT to ""),
                baseFields + mapOf(PRODUCT_NAME_ENGLISH to "Length", CASE_LENGTH to "3.00", CASE_DIMENSIONS_UNIT to ""),
                baseFields + mapOf(PRODUCT_NAME_ENGLISH to "Width", CASE_WIDTH to "3.00", CASE_DIMENSIONS_UNIT to ""),
                baseFields + mapOf(PRODUCT_NAME_ENGLISH to "Height", CASE_HEIGHT to "3.00", CASE_DIMENSIONS_UNIT to ""),
            ),
        )

        result.assertOverview(productsCreatedCount = 4L)
    }

    @Test
    @RunJobs
    fun `case measurement prepack validations are ignored without a selling method column`() {
        val prepackFields = withoutSellingMethod() + mapOf(
            OPTION_1_NAME to "Size|Prepack",
            OPTION_1_VALUE to "1-2-1; S-M-L",
            OPTION_2_NAME to "Feel",
            OPTION_2_VALUE to "Safe",
            CASE_WEIGHT to "550",
            CASE_WEIGHT_UNIT to POUNDS.asHumanReadableShorthand()!!,
            CASE_HEIGHT to "550",
            CASE_LENGTH to "550",
            CASE_WIDTH to "550",
            CASE_DIMENSIONS_UNIT to CENTIMETERS.asHumanReadableShorthand()!!,
        )
        val differentMeasurements = listOf(
            CASE_WEIGHT to "549",
            CASE_WEIGHT_UNIT to KILOGRAMS.asHumanReadableShorthand()!!,
            CASE_HEIGHT to "549",
            CASE_LENGTH to "549",
            CASE_WIDTH to "549",
            CASE_DIMENSIONS_UNIT to INCHES.asHumanReadableShorthand()!!,
        )

        for ((index, differentMeasurement) in differentMeasurements.withIndex()) {
            val packFields = prepackFields + (PRODUCT_NAME_ENGLISH to "$TEST_PRODUCT $index")

            val result = submit(
                listOf(packFields, packFields + (OPTION_1_VALUE to "1-2-1; M-L-XL") + differentMeasurement),
            )

            result.assertOverview(productsCreatedCount = 1L)
        }
    }

    private fun withoutSellingMethod(): Map<ProductColumnIdentifier, Any> {
        return validBaseProductFields.filterKeys { it != SELLING_METHOD } + (MIN_ORDER_QUANTITY_TYPE to "Case Pack")
    }

    private fun submit(rows: List<Map<ProductColumnIdentifier, Any>>): ImportRunResult {
        return bulkImportRunResults.submit(brandUser, rows, listOf(IMAGE_NAME))
    }
}
