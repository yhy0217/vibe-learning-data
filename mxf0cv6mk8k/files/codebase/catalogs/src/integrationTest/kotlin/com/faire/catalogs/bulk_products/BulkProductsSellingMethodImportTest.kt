package com.faire.catalogs.bulk_products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_PACKAGE_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_PACKAGE_HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_PACKAGE_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_PACKAGE_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_PACKAGE_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_PACKAGE_WIDTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_WIDTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WIDTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WIDTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_IMAGES
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_ENGLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TOKEN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SELLING_METHOD
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STATUS_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_WHOLESALE
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.asHumanReadableShorthand
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.measurements.DistanceUnit.CENTIMETERS
import com.faire.proto.measurements.DistanceUnit.INCHES
import com.faire.proto.measurements.MassUnit.GRAMS
import com.faire.proto.measurements.MassUnit.KILOGRAMS
import com.faire.proto.measurements.MassUnit.POUNDS
import com.faire.proto.measurements.Measurements
import com.faire.taxonomy.DefaultTaxonomyTypeTestUtil
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val JEANS = "Jeans"
private const val IMAGE_NAME = "image.jpg"
private const val TEST_PRODUCT = "Test product"
private const val IN_CASES = "In cases"
private const val IN_OPEN_SIZING = "In open sizing"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductsSellingMethodImportTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var bulkProductsTestBrandUsers: BulkProductsTestBrandUsers

    @Inject
    private lateinit var bulkImportRunResults: BulkImportRunResults

    @Inject
    private lateinit var defaultTaxonomyTypeTestUtil: DefaultTaxonomyTypeTestUtil

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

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

    private val updateMeasurements = Measurements(
        weight = 50.00,
        massUnit = POUNDS,
        length = 250.00,
        width = 250.00,
        height = 250.00,
        distanceUnit = CENTIMETERS,
    )

    @BeforeEach
    fun setUp() {
        defaultTaxonomyTypeTestUtil.getOrCreateTaxonomyTypeByEnglishName(JEANS)
        brandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser()
    }

    @Test
    @RunJobs
    fun `new products can be created with item measurements in the specified units`() {
        assertCreatingProductWithMeasurements(
            measurementColumns = ::itemMeasurementColumns,
            optionMeasurements = ProductOption::measurements,
        )
    }

    @Test
    @RunJobs
    fun `existing product item measurements can be updated`() {
        val existingProduct = seedProduct(TEST_PRODUCT)

        val result = submit(
            listOf(
                validBaseProductFields + (PRODUCT_TOKEN to existingProduct.token!!) +
                    itemMeasurementColumns(updateMeasurements),
            ),
        )

        result.assertOverview(productsUpdatedCount = 1L)
        assertThat(result.product(TEST_PRODUCT).options.single().measurements).isEqualTo(updateMeasurements)
    }

    @Test
    @RunJobs
    fun `existing products can be given prepacks for every selling method with the right case size and MOQ`() {
        val prepackColumns = mapOf(OPTION_1_NAME to "Size|Prepack", OPTION_1_VALUE to "1-2; S-M")
        val products = List(3) { productBuilderProvider.get().addVariations("Size", "S", "M").build(brandUser.brand) }

        val result = submit(
            listOf(
                validBaseProductFields + (PRODUCT_TOKEN to products[0].token!!) + prepackColumns,
                inCasesRow() + (PRODUCT_TOKEN to products[1].token!!) + prepackColumns,
                inOpenSizingRow() + (PRODUCT_TOKEN to products[2].token!!) + prepackColumns,
            ),
        )

        result.assertOverview(productsUpdatedCount = 3L)
        assertSellingMethodsWithPrepacks(result)
    }

    @Test
    @RunJobs
    fun `products sold in prepacks can be created for every selling method with the right case size and MOQ`() {
        val prepackColumns = mapOf(OPTION_1_NAME to "Size|Prepack", OPTION_1_VALUE to "1-2-2-1; S-M-L-XL")

        val result = submit(
            listOf(
                validBaseProductFields + prepackColumns,
                inCasesRow() + prepackColumns,
                inOpenSizingRow() + prepackColumns,
            ),
        )

        result.assertOverview(productsCreatedCount = 3L)
        assertSellingMethodsWithPrepacks(result)
    }

    @Test
    @RunJobs
    fun `new products can be created with case measurements in the specified units`() {
        assertCreatingProductWithMeasurements(
            measurementColumns = ::caseMeasurementColumns,
            optionMeasurements = ProductOption::caseMeasurements,
        )
    }

    @Test
    @RunJobs
    fun `new products can be created with case-package measurements in the specified units`() {
        assertCreatingProductWithMeasurements(
            measurementColumns = { measurements ->
                measurementColumns(
                    measurements = measurements,
                    weight = CASE_PACKAGE_WEIGHT,
                    weightUnit = CASE_PACKAGE_WEIGHT_UNIT,
                    width = CASE_PACKAGE_WIDTH,
                    length = CASE_PACKAGE_LENGTH,
                    height = CASE_PACKAGE_HEIGHT,
                    distanceUnit = CASE_PACKAGE_DIMENSIONS_UNIT,
                )
            },
            optionMeasurements = ProductOption::caseMeasurements,
        )
    }

    @Test
    @RunJobs
    fun `new products can be created with packaged measurements in the specified units`() {
        assertCreatingProductWithMeasurements(
            measurementColumns = { measurements ->
                measurementColumns(
                    measurements = measurements,
                    weight = PACKAGED_WEIGHT,
                    weightUnit = PACKAGED_WEIGHT_UNIT,
                    width = PACKAGED_WIDTH,
                    length = PACKAGED_LENGTH,
                    height = PACKAGED_HEIGHT,
                    distanceUnit = PACKAGED_DIMENSIONS_UNIT,
                )
            },
            optionMeasurements = ProductOption::caseMeasurements,
        )
    }

    @Test
    @RunJobs
    fun `existing product case measurements can be updated`() {
        val existingProduct = seedProduct(TEST_PRODUCT)

        val result = submit(
            listOf(
                validBaseProductFields + (PRODUCT_TOKEN to existingProduct.token!!) +
                    caseMeasurementColumns(updateMeasurements),
            ),
        )

        result.assertOverview(productsUpdatedCount = 1L)
        assertThat(result.product(TEST_PRODUCT).options.single().caseMeasurements).isEqualTo(updateMeasurements)
    }

    @Test
    @RunJobs
    fun `products sold by the item and in open sizing can have case measurements`() {
        val result = submit(
            listOf(
                validBaseProductFields + caseMeasurementColumns(updateMeasurements),
                inOpenSizingRow() + (OPTION_1_VALUE to "Small") + caseMeasurementColumns(updateMeasurements),
            ),
        )

        result.assertOverview(productsCreatedCount = 2L)
        assertThat(result.product(TEST_PRODUCT).options.single().caseMeasurements).isEqualTo(updateMeasurements)
        assertThat(result.product(IN_OPEN_SIZING).options.single().caseMeasurements).isEqualTo(updateMeasurements)
    }

    @Test
    @RunJobs
    fun `measurement units without values do not set any measurements`() {
        val unitsOnly = Measurements(massUnit = POUNDS, distanceUnit = CENTIMETERS)

        val result = submit(
            listOf(validBaseProductFields + caseMeasurementColumns(unitsOnly) + itemMeasurementColumns(unitsOnly)),
        )

        result.assertOverview(productsCreatedCount = 1L)
        with(result.product(TEST_PRODUCT).options.single()) {
            assertThat(caseMeasurements).isNull()
            assertThat(measurements).isEqualTo(Measurements())
        }
    }

    @Test
    @RunJobs
    fun `item and case measurements apply to every size of a Multiple row`() {
        val result = submit(
            listOf(
                validBaseProductFields + mapOf(OPTION_1_NAME to "Size|Multiple", OPTION_1_VALUE to "S,M,L") +
                    itemMeasurementColumns(updateMeasurements) + caseMeasurementColumns(updateMeasurements),
            ),
        )

        result.assertOverview(productsCreatedCount = 1L)
        with(result.product(TEST_PRODUCT).options) {
            assertThat(this).hasSize(3)
            assertThat(map { it.measurements }).containsOnly(updateMeasurements)
            assertThat(map { it.caseMeasurements }).containsOnly(updateMeasurements)
        }
    }

    private fun assertCreatingProductWithMeasurements(
        measurementColumns: (Measurements) -> Map<ProductColumnIdentifier, String>,
        optionMeasurements: ProductOption.() -> Measurements?,
    ) {
        val measurementsByVariant = mapOf(
            "Var1" to updateMeasurements,
            "Var2" to Measurements(
                weight = 30.00,
                massUnit = POUNDS,
                length = 720.00,
                width = 720.00,
                height = 720.00,
                distanceUnit = CENTIMETERS,
            ),
            "Var3" to Measurements(
                weight = 700.00,
                massUnit = GRAMS,
                length = 230.00,
                width = 230.00,
                height = 230.00,
                distanceUnit = INCHES,
            ),
        )
        val heavyMeasurements = Measurements(
            weight = 5.00,
            massUnit = KILOGRAMS,
            length = 2500.00,
            width = 2500.00,
            height = 2500.00,
            distanceUnit = CENTIMETERS,
        )
        val variantRows = measurementsByVariant.map { (variant, measurements) ->
            validBaseProductFields + mapOf(OPTION_1_NAME to "Var", OPTION_1_VALUE to variant) +
                measurementColumns(measurements)
        }

        val result = submit(
            variantRows +
                (validBaseProductFields + (PRODUCT_NAME_ENGLISH to "Heavyyy") + measurementColumns(heavyMeasurements)),
        )

        result.assertOverview(productsCreatedCount = 2L)
        val measurementsByCreatedVariant = result.product(TEST_PRODUCT).options
            .associate { it.variations.single().value_ to it.optionMeasurements() }
        assertThat(measurementsByCreatedVariant).isEqualTo(measurementsByVariant)
        assertThat(result.product("Heavyyy").options.single().optionMeasurements()).isEqualTo(heavyMeasurements)
    }

    private fun assertSellingMethodsWithPrepacks(result: ImportRunResult) {
        assertThat(result.productsByName.values).allSatisfy { product ->
            assertThat(product.options.map { it.soldInPrePacks }).contains(true)
        }
        assertThat(result.productsByName.mapValues { (_, product) -> product.caseSizeAndMoq() }).isEqualTo(
            mapOf(
                TEST_PRODUCT to CaseSizeAndMoq(caseSize = 1L, minOrderQuantity = 1L, openSizingMinOrderQuantity = 0L),
                IN_CASES to CaseSizeAndMoq(caseSize = 5L, minOrderQuantity = 5L, openSizingMinOrderQuantity = 0L),
                IN_OPEN_SIZING to CaseSizeAndMoq(caseSize = 1L, minOrderQuantity = 0L, openSizingMinOrderQuantity = 1L),
            ),
        )
    }

    private fun inCasesRow(): Map<ProductColumnIdentifier, Any> {
        return validBaseProductFields + mapOf(
            PRODUCT_NAME_ENGLISH to IN_CASES,
            SELLING_METHOD to "By the case",
            CASE_QUANTITY to "5",
            MINIMUM_ORDER_QUANTITY to "5",
        )
    }

    private fun inOpenSizingRow(): Map<ProductColumnIdentifier, Any> {
        return validBaseProductFields + mapOf(
            PRODUCT_NAME_ENGLISH to IN_OPEN_SIZING,
            SELLING_METHOD to "Open sizing",
            OPTION_1_NAME to "Size",
            OPTION_1_VALUE to "S",
        )
    }

    private fun seedProduct(name: String): Product {
        return productBuilderProvider.get().setName(name).build(brandUser.brand)
    }

    private fun submit(rows: List<Map<ProductColumnIdentifier, Any>>): ImportRunResult {
        return bulkImportRunResults.submit(brandUser, rows, listOf(IMAGE_NAME))
    }

    private fun itemMeasurementColumns(measurements: Measurements): Map<ProductColumnIdentifier, String> {
        return measurementColumns(
            measurements = measurements,
            weight = ITEM_WEIGHT,
            weightUnit = ITEM_WEIGHT_UNIT,
            width = ITEM_WIDTH,
            length = ITEM_LENGTH,
            height = ITEM_HEIGHT,
            distanceUnit = ITEM_DIMENSIONS_UNIT,
        )
    }

    private fun caseMeasurementColumns(measurements: Measurements): Map<ProductColumnIdentifier, String> {
        return measurementColumns(
            measurements = measurements,
            weight = CASE_WEIGHT,
            weightUnit = CASE_WEIGHT_UNIT,
            width = CASE_WIDTH,
            length = CASE_LENGTH,
            height = CASE_HEIGHT,
            distanceUnit = CASE_DIMENSIONS_UNIT,
        )
    }

    private fun measurementColumns(
        measurements: Measurements,
        weight: ProductColumnIdentifier,
        weightUnit: ProductColumnIdentifier,
        width: ProductColumnIdentifier,
        length: ProductColumnIdentifier,
        height: ProductColumnIdentifier,
        distanceUnit: ProductColumnIdentifier,
    ): Map<ProductColumnIdentifier, String> {
        return mapOf(
            weight to (measurements.weight?.toString() ?: ""),
            weightUnit to (measurements.massUnit?.asHumanReadableShorthand() ?: ""),
            width to (measurements.width?.toString() ?: ""),
            length to (measurements.length?.toString() ?: ""),
            height to (measurements.height?.toString() ?: ""),
            distanceUnit to (measurements.distanceUnit?.asHumanReadableShorthand() ?: ""),
        )
    }

    private fun Product.caseSizeAndMoq(): CaseSizeAndMoq {
        return CaseSizeAndMoq(
            caseSize = unitMultiplier,
            minOrderQuantity = minOrderQuantity,
            openSizingMinOrderQuantity = perStyleMinOrderQuantity,
        )
    }

    private data class CaseSizeAndMoq(
        val caseSize: Long?,
        val minOrderQuantity: Long?,
        val openSizingMinOrderQuantity: Long?,
    )
}
