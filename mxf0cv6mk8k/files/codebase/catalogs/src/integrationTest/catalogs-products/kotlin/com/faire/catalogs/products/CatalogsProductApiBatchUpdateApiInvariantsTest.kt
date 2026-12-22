package com.faire.catalogs.products

import com.faire.api.isBadRequest
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.taxonomy.createTaxonomyAttributeValues
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.product.ApparelAttributes
import com.faire.proto.data.Product
import com.faire.proto.data.ProductInformation
import com.faire.proto.data.ProductInformation.FieldName.FOOD_AND_BEVERAGE_INGREDIENTS
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.proto.product.SubmitProductBatchUpdateRequest
import com.faire.proto.product.SubmitProductBatchUpdateRequest.ProductOptionUpdate
import com.faire.proto.product.SubmitProductBatchUpdateRequest.ProductUpdate
import com.faire.scenario.TestScenarioRunner
import com.faire.taxonomy.toProductTaxonomyAttributeMultipleValues
import com.faire.taxonomy.toProductTaxonomyAttributeValues
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductApiBatchUpdateApiInvariantsTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var testScenarioFactory: BatchUpdateTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var adminUser: AdminUserTester
    private lateinit var products: List<Product>

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)

        brand = testScenario.brand
        brandUser = testScenario.brandUserTester
        adminUser = testScenario.adminUser
        products = testScenario.products
    }

    @Test
    @RunJobs
    fun `service rejects non-null values when value is not patching`() {
        val product = products[0]
        val baseUpdate = ProductUpdate(token = product.token)
        val baseOptionUpdate = ProductOptionUpdate(token = product.options.single().token)

        val invalidPatchUpdates = listOf(
            baseUpdate.copy(
                madeInCountry = "FRA",
                patchMadeInCountry = false,
            ),
            baseUpdate.copy(
                taxonomyTypeToken = "value",
                patchTaxonomyTypeToken = false,
            ),
            baseUpdate.copy(
                makerBestSeller = true,
                patchMakerBestSeller = false,
            ),
            baseUpdate.copy(
                unitMultiplier = 2L,
                patchUnitMultiplier = false,
            ),
            baseUpdate.copy(
                allowSalesWhenOutOfStock = true,
                patchAllowSalesWhenOutOfStock = false,
            ),
            baseUpdate.copy(
                minOrderQuantity = 20L,
                patchMinOrderQuantity = false,
            ),
            baseUpdate.copy(
                name = "Product 1",
                patchName = false,
            ),
            baseUpdate.copy(
                preorderable = true,
                patchPreorderable = false,
            ),
            baseUpdate.copy(
                options = listOf(
                    baseOptionUpdate.copy(
                        measurements = Measurements(
                            massUnit = MassUnit.GRAMS,
                            weight = 7.0,
                            distanceUnit = DistanceUnit.CENTIMETERS,
                            length = 6.0,
                            width = 5.0,
                            height = 4.0,
                        ),
                        patchMeasurements = false,
                    ),
                ),
            ),
            baseUpdate.copy(
                options = listOf(
                    baseOptionUpdate.copy(
                        onHandUnits = 8L,
                        patchOnHandUnits = false,
                    ),
                ),
            ),
            baseUpdate.copy(
                options = listOf(
                    baseOptionUpdate.copy(
                        brandCode = "My Brand Code",
                        patchBrandCode = false,
                    ),
                ),
            ),
            baseUpdate.copy(
                options = listOf(
                    baseOptionUpdate.copy(
                        gtin = "12345670",
                        patchGtin = false,
                    ),
                ),
            ),
            baseUpdate.copy(
                options = listOf(
                    baseOptionUpdate.copy(
                        fulfillmentBarcodes = listOf("fulfillment_barcode"),
                        patchFulfillmentBarcodes = false,
                    ),
                ),
            ),
            baseUpdate.copy(
                options = listOf(
                    baseOptionUpdate.copy(
                        tariffCode = "654321",
                        patchTariffCode = false,
                    ),
                ),
            ),
            baseUpdate.copy(
                options = listOf(
                    baseOptionUpdate.copy(
                        prices = listOf(
                            ProductOption.Price(
                                geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                                retailPrice = moneyOf(18_00L, CurrencyUnit.USD),
                                wholesalePrice = moneyOf(9_00L, CurrencyUnit.USD),
                            ),
                        ),
                        patchPrices = false,
                    ),
                ),
            ),
            baseUpdate.copy(
                productInformation = listOf(
                    ProductInformation(
                        FOOD_AND_BEVERAGE_INGREDIENTS,
                        "Edible gold",
                    ),
                ),
                patchProductInformation = false,
            ),
            baseUpdate.copy(
                attributeValues = getTestAttributeValues(),
                patchAttributeValues = false,
            ),
        )

        for (invalidUpdate in invalidPatchUpdates) {
            assertThatThrownBy { brandUser.submitBatchProductUpdate(invalidUpdate) }.isBadRequest()
        }
    }

    @Test
    @RunJobs
    fun `service rejects null and empty list values when value is patching`() {
        val product = products[0]
        val baseUpdate = ProductUpdate(token = product.token)
        val baseOptionUpdate = ProductOptionUpdate(token = product.options.single().token)

        val invalidPatchUpdates = listOf(
            baseUpdate.copy(patchTaxonomyTypeToken = true),
            baseUpdate.copy(patchMakerBestSeller = true),
            baseUpdate.copy(patchUnitMultiplier = true),
            baseUpdate.copy(patchAllowSalesWhenOutOfStock = true),
            baseUpdate.copy(patchMinOrderQuantity = true),
            baseUpdate.copy(patchName = true),
            baseUpdate.copy(patchPreorderable = true),
            baseUpdate.copy(patchProductInformation = true),
            baseUpdate.copy(productInformation = listOf(), patchProductInformation = true),
            baseUpdate.copy(options = listOf(baseOptionUpdate.copy(patchMeasurements = true))),
            baseUpdate.copy(options = listOf(baseOptionUpdate.copy(patchBrandCode = true))),
            baseUpdate.copy(options = listOf(baseOptionUpdate.copy(prices = listOf(), patchPrices = true))),
        )

        for (invalidUpdate in invalidPatchUpdates) {
            assertThatThrownBy { brandUser.submitBatchProductUpdate(invalidUpdate) }.isBadRequest()
        }
    }

    @Test
    @RunJobs
    fun `empty update is rejected`() {
        assertThatThrownBy {
            brandUser.submitBatchProductUpdate(SubmitProductBatchUpdateRequest(products = listOf()))
        }.isBadRequest("Batch update requires products")
    }

    @Test
    @RunJobs
    fun `products must be owned by brand`() {
        val otherBrand = brandBuilderProvider.get().build()
        val otherBrandUser = brandUserTesterFactory.signUp(otherBrand)

        val product = products[0]

        assertThatThrownBy {
            otherBrandUser.submitBatchProductUpdate(
                SubmitProductBatchUpdateRequest(
                    products = listOf(ProductUpdate(token = product.token)),
                ),
            )
        }.isBadRequest("Invalid products in batch update")

        assertThatThrownBy {
            otherBrandUser.submitBatchProductUpdate(
                SubmitProductBatchUpdateRequest(
                    products = listOf(ProductUpdate(token = "p_invalid")),
                ),
            )
        }.isBadRequest("Invalid products in batch update")
    }

    @Test
    @RunJobs
    fun `product options must belong to parent products`() {
        val product1 = products[0]
        val product2 = products[1]

        assertThatThrownBy {
            brandUser.submitBatchProductUpdate(
                SubmitProductBatchUpdateRequest(
                    products = listOf(
                        ProductUpdate(
                            token = product1.token,
                            options = listOf(
                                ProductOptionUpdate(
                                    token = product2.options.single().token,
                                ),
                            ),
                        ),
                    ),
                ),
            )
        }.isBadRequest("Invalid product options in batch update")

        assertThatThrownBy {
            brandUser.submitBatchProductUpdate(
                SubmitProductBatchUpdateRequest(
                    products = listOf(
                        ProductUpdate(
                            token = product1.token,
                            options = listOf(
                                ProductOptionUpdate(
                                    token = "po_invalid",
                                ),
                            ),
                        ),
                    ),
                ),
            )
        }.isBadRequest("Invalid product options in batch update")
    }

    private fun getTestAttributeValues(): List<ProductTaxonomyAttributeValues> {
        val (seasonAttribute, seasonAttributeValues) = adminUser.createTaxonomyAttributeValues(
            ApparelAttributes.SEASON,
            listOf(ApparelAttributes.SPRING_SUMMER),
        )

        val (careAttribute, careAttributeValues) = adminUser.createTaxonomyAttributeValues(
            ApparelAttributes.CARE_INSTRUCTIONS,
            listOf(ApparelAttributes.HAND_WASH, ApparelAttributes.MACHINE_WASH),
        )

        return listOf(
            (seasonAttribute to seasonAttributeValues.single()).toProductTaxonomyAttributeValues(),
            (careAttribute to careAttributeValues).toProductTaxonomyAttributeMultipleValues(),
        )
    }
}
