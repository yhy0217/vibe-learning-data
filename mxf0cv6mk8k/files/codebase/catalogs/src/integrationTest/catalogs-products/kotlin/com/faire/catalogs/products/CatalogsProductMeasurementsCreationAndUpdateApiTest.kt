package com.faire.catalogs.products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.product.getDefaultOption
import com.faire.products.taxonomy.getTaxonomyTypeByEnglishName
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.DistanceUnit.CENTIMETERS
import com.faire.proto.measurements.DistanceUnit.METERS
import com.faire.proto.measurements.MassUnit.GRAMS
import com.faire.proto.measurements.MassUnit.POUNDS
import com.faire.proto.measurements.Measurements
import com.faire.proto.product.SubmitProductBatchUpdateRequest
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.scenario.TestScenarioRunner
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.faire.taxonomy.toTaxonomyType
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class CatalogsProductMeasurementsCreationAndUpdateApiTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var measurementsTestScenarioFactory: MeasurementsTestScenario.Factory

    @Inject
    private lateinit var catalogTaxonomyTypeUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brandUser: BrandUserTester
    private lateinit var testScenario: MeasurementsTestScenario
    private lateinit var caseMeasurement: Measurements
    private lateinit var patchedCaseMeasurement: Measurements

    @BeforeEach
    fun setup() {
        testScenario = testScenarioRunner.setup(measurementsTestScenarioFactory)
        catalogTaxonomyTypeUtils.createTaxonomiesForTest()
        brandUser = testScenario.brandUser

        caseMeasurement = Measurements(
            massUnit = GRAMS,
            weight = 1.0,
            distanceUnit = CENTIMETERS,
            length = 2.0,
            width = 3.0,
            height = 4.0,
        )
        patchedCaseMeasurement = Measurements(
            massUnit = POUNDS,
            weight = 5.0,
            distanceUnit = METERS,
            length = 5.0,
            width = 6.0,
            height = 7.0,
        )
    }

    @Test
    @RunJobs
    fun `item and case measurements can be created through API`() {
        val firstProductOption = ProductOption(
            measurements = Measurements(weight = 3.0, massUnit = POUNDS),
            caseMeasurements = Measurements(height = 3.0, width = 5.0, distanceUnit = CENTIMETERS),
        )
        val secondProductOption = ProductOption(
            measurements = Measurements(weight = 10.0, massUnit = GRAMS),
            caseMeasurements = Measurements(height = 5.0, length = 120.0, distanceUnit = DistanceUnit.INCHES),
        )

        val createdProduct = brandUser.createProduct(
            craftProduct(listOf(firstProductOption, secondProductOption)),
        ).product!!

        with(brandUser.getProduct(createdProduct.token!!)) {
            val createdFirstOption = options.single { it.displayName == "Var1" }
            val createdSecondOptions = options.single { it.displayName == "Var2" }

            assertThat(createdFirstOption)
                .extracting { it.measurements to it.caseMeasurements }
                .isEqualTo(firstProductOption.measurements to firstProductOption.caseMeasurements)

            assertThat(createdSecondOptions)
                .extracting { it.measurements to it.caseMeasurements }
                .isEqualTo(secondProductOption.measurements to secondProductOption.caseMeasurements)
        }
    }

    @Test
    fun `creating option with null or empty measurements, option measurements for item is empty and null for case`() {
        val firstProductOption = ProductOption(measurements = Measurements(), caseMeasurements = Measurements())
        val secondProductOption = ProductOption(measurements = null, caseMeasurements = null)

        val createdProduct = brandUser.createProduct(
            craftProduct(listOf(firstProductOption, secondProductOption)),
        ).product!!

        with(brandUser.getProduct(createdProduct.token!!)) {
            val createdFirstOption = options.single { it.displayName == "Var1" }
            val createdSecondOptions = options.single { it.displayName == "Var2" }

            assertThat(createdFirstOption)
                .extracting { it.measurements to it.caseMeasurements }
                .isEqualTo(Measurements() to null)

            assertThat(createdSecondOptions)
                .extracting { it.measurements to it.caseMeasurements }
                .isEqualTo(Measurements() to null)
        }
    }

    @Test
    fun `item and case measurements can be updated to be empty`() {
        val productOptionWithMeasurements = ProductOption(
            measurements = Measurements(weight = 1.0, massUnit = POUNDS),
            caseMeasurements = Measurements(height = 1.0, width = 5.0, distanceUnit = CENTIMETERS),
        )

        val createdProduct = brandUser.createProduct(
            craftProduct(listOf(productOptionWithMeasurements)),
        ).product!!

        val productToUpdate = createdProduct.copy(
            options = listOf(
                createdProduct.options.single().copy(measurements = Measurements(), caseMeasurements = Measurements()),
            ),
        )

        brandUser.updateProduct(productToUpdate)

        assertThat(brandUser.getProduct(createdProduct.token!!).getDefaultOption())
            .extracting { it.measurements to it.caseMeasurements }
            .isEqualTo(Measurements() to Measurements())
    }

    @Test
    fun `trying to update item and case measurements to be null will be a no-op`() {
        val productOptionWithMeasurements = ProductOption(
            measurements = Measurements(weight = 1.0, massUnit = POUNDS),
            caseMeasurements = Measurements(height = 1.0, width = 5.0, distanceUnit = CENTIMETERS),
        )

        val createdProduct = brandUser.createProduct(
            craftProduct(listOf(productOptionWithMeasurements)),
        ).product!!

        val productToUpdate = createdProduct.copy(
            options = listOf(
                createdProduct.options.single().copy(measurements = null, caseMeasurements = null),
            ),
        )

        brandUser.updateProduct(productToUpdate)

        assertThat(brandUser.getProduct(createdProduct.token!!).getDefaultOption())
            .extracting { it.measurements to it.caseMeasurements }
            .isEqualTo(productOptionWithMeasurements.measurements to productOptionWithMeasurements.caseMeasurements)
    }

    @Test
    fun `product options item and case measurements can be updated to have new values and units`() {
        val itemMeasurements = Measurements(weight = 1.0, massUnit = POUNDS)
        val caseMeasurements = Measurements(height = 1.0, width = 5.0, distanceUnit = CENTIMETERS)
        val productOptionWithMeasurements = ProductOption(
            measurements = itemMeasurements,
            caseMeasurements = caseMeasurements,
        )

        val createdProduct = brandUser.createProduct(
            craftProduct(listOf(productOptionWithMeasurements)),
        ).product!!

        val productToUpdate = createdProduct.copy(
            options = listOf(
                createdProduct.options.single()
                    .copy(measurements = caseMeasurements, caseMeasurements = itemMeasurements),
            ),
        )

        brandUser.updateProduct(productToUpdate)

        assertThat(brandUser.getProduct(createdProduct.token!!).getDefaultOption())
            .extracting { it.measurements to it.caseMeasurements }
            .isEqualTo(caseMeasurements to itemMeasurements)
    }

    @Test
    @RunJobs
    fun `batch product update adding new case measurement`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        val request = SubmitProductBatchUpdateRequest(
            products = listOf(
                SubmitProductBatchUpdateRequest.ProductUpdate(
                    token = product.token,
                    options = listOf(
                        SubmitProductBatchUpdateRequest.ProductOptionUpdate(
                            token = product.options.single().token,
                            caseMeasurements = patchedCaseMeasurement,
                            patchCaseMeasurements = true,
                        ),
                    ),
                ),
            ),
        )
        brandUser.submitBatchProductUpdate(request)
        val patchedProduct = brandUser.getProduct(product.token!!)
        assertThat(patchedProduct.options.single().caseMeasurements!!).isEqualTo(patchedCaseMeasurement)
    }

    @Test
    @RunJobs
    fun `batch product update case measurement with null throws error`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        val request = SubmitProductBatchUpdateRequest(
            products = listOf(
                SubmitProductBatchUpdateRequest.ProductUpdate(
                    token = product.token,
                    options = listOf(
                        SubmitProductBatchUpdateRequest.ProductOptionUpdate(
                            token = product.options.single().token,
                            caseMeasurements = null,
                            patchCaseMeasurements = true,
                        ),
                    ),
                ),
            ),
        )

        assertThatThrownBy { brandUser.submitBatchProductUpdate(request) }
            .hasMessageContaining("caseMeasurements cannot be null when patching")
    }

    @Test
    @RunJobs
    fun `batch product update case measurement with new case measurement`() {
        val productOptionWithMeasurements = ProductOption(
            measurements = Measurements(GRAMS, 1.0, CENTIMETERS, 1.0, 1.0, 1.0),
            caseMeasurements = caseMeasurement,
        )
        val createdProduct = brandUser.createProduct(craftProduct(listOf(productOptionWithMeasurements))).product!!

        val request = SubmitProductBatchUpdateRequest(
            products = listOf(
                SubmitProductBatchUpdateRequest.ProductUpdate(
                    token = createdProduct.token,
                    options = listOf(
                        SubmitProductBatchUpdateRequest.ProductOptionUpdate(
                            token = createdProduct.options.single().token,
                            caseMeasurements = patchedCaseMeasurement,
                            patchCaseMeasurements = true,
                        ),
                    ),
                ),
            ),
        )
        brandUser.submitBatchProductUpdate(request)
        val patchedProduct = brandUser.getProduct(createdProduct.token!!)
        assertThat(patchedProduct.options.single().caseMeasurements!!).isEqualTo(patchedCaseMeasurement)
    }

    @Test
    @RunJobs
    fun `batch product does not update case measurement when patchCaseMeasurements is false`() {
        val productOptionWithMeasurements = ProductOption(
            measurements = Measurements(weight = 1.0, massUnit = POUNDS),
            caseMeasurements = caseMeasurement,
        )
        val createdProduct = brandUser.createProduct(craftProduct(listOf(productOptionWithMeasurements))).product!!

        val request = SubmitProductBatchUpdateRequest(
            products = listOf(
                SubmitProductBatchUpdateRequest.ProductUpdate(
                    token = createdProduct.token,
                    options = listOf(
                        SubmitProductBatchUpdateRequest.ProductOptionUpdate(
                            token = createdProduct.options.single().token,
                            caseMeasurements = patchedCaseMeasurement,
                            patchCaseMeasurements = true,
                        ),
                    ),
                ),
            ),
        )
        brandUser.submitBatchProductUpdate(request)
        val patchedProduct = brandUser.getProduct(createdProduct.token!!)
        assertThat(patchedProduct.options.single().caseMeasurements!!).isEqualTo(patchedCaseMeasurement)
    }

    @Test
    fun `can update product option to have case measurements when it previously did not have`() {
        val productOptionWithoutCaseMeasurements = ProductOption(caseMeasurements = null)

        val createdProduct = brandUser.createProduct(
            craftProduct(listOf(productOptionWithoutCaseMeasurements)),
        ).product!!

        val caseMeasurements = Measurements(height = 1.0, width = 5.0, distanceUnit = CENTIMETERS)
        val productToUpdate = createdProduct.copy(
            options = listOf(
                createdProduct.options.single()
                    .copy(caseMeasurements = caseMeasurements),
            ),
        )

        brandUser.updateProduct(productToUpdate)

        assertThat(brandUser.getProduct(createdProduct.token!!).getDefaultOption().caseMeasurements)
            .isEqualTo(caseMeasurements)
    }

    private fun craftProduct(options: List<ProductOption>): Product {
        val variations = if (options.size == 1) {
            listOf()
        } else {
            (1..options.size).map { ProductVariation("Var", "Var$it") }
        }
        val optionsToSet = options.mapIndexed { idx, option ->
            option.copy(
                wholesalePriceCents = 100L,
                retailPriceCents = 200L,
                variations = listOfNotNull(variations.elementAtOrNull(idx)),
            )
        }

        val variationEntryValues = optionsToSet.mapNotNull { it.variations.singleOrNull()?.value_ }
        return Product(
            brandToken = brandUser.brandToken,
            name = "Product",
            lifecycleState = Product.LifecycleState.PUBLISHED,
            variationMap = if (variationEntryValues.isEmpty()) {
                ProductVariationMap()
            } else {
                ProductVariationMap(listOf(ProductVariationMap.Entry("Var", variationEntryValues)))
            },
            images = listOf(Image(url = "http://i/nf-sp.jpg")),
            unitMultiplier = 1,
            minOrderQuantity = 1,
            options = optionsToSet,
            taxonomyType = serviceEventFixture.getTaxonomyTypeByEnglishName(name = "Coffee Beans").toTaxonomyType(),
        )
    }

    private class MeasurementsTestScenario(
        val brandUser: BrandUserTester,
    ) : TestScenario {

        @Singleton
        class Factory @Inject internal constructor(
            private val brandBuilderProvider: Provider<BrandBuilder>,
            private val brandUserTesterFactory: BrandUserTester.Factory,
            private val taxonomyTypeTestUtils: ReplicatedTaxonomyTypeTestUtils,
        ) : TestScenarioFactory<MeasurementsTestScenario>() {
            override fun create(): MeasurementsTestScenario {
                taxonomyTypeTestUtils.createTaxonomiesForTest()
                return MeasurementsTestScenario(brandUserTesterFactory.signUp(brandBuilderProvider.get().build()))
            }
        }
    }
}
