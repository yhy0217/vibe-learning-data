package com.faire.catalogs.products

import com.faire.address.Country.USA
import com.faire.api.isBadRequest
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogProductTaxonomyTypeSourceTable
import com.faire.catalogs.product_change_history.FakeProductChangeSourceContext
import com.faire.catalogs.product_change_history.FakeProductChangeSourceContextModule
import com.faire.catalogs.taxonomy.createTaxonomyAttributeValues
import com.faire.catalogs.taxonomy.getTaxonomyTypes
import com.faire.catalogs.taxonomy.updateAttributeAndValuesToTaxonomyTypeMappings
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.inventory.OrderInventoryTestUtils
import com.faire.catalogs.test.inventory.getOptionInventories
import com.faire.catalogs.test.inventory.getOptionInventoriesByTokens
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.catalogs.test.users.MakerEditorUserTester
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toIso8601
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.toBrandProductOptionUpdate
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ApparelAttributes
import com.faire.product.ProductBuilder
import com.faire.product.setTimeForPreorderDates
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.InventoryQuantity
import com.faire.proto.data.Product
import com.faire.proto.data.ProductInformation
import com.faire.proto.data.ProductInformation.FieldName.APPAREL_FABRIC_CONTENT
import com.faire.proto.data.ProductInformation.FieldName.BEAUTY_AND_WELLNESS_INGREDIENTS
import com.faire.proto.data.ProductInformation.FieldName.FOOD_AND_BEVERAGE_INGREDIENTS
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.ProductTaxonomyTypeSource.Status
import com.faire.proto.data.ProductTaxonomyTypeSource.Status.SPECIFIED_BY_BRAND
import com.faire.proto.data.ProductVariationMapTaxonomyAttributes
import com.faire.proto.data.ProductVariationValueTaxonomyAttributeValues
import com.faire.proto.external.api.BatchOperationItem
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.measurements.DistanceUnit.CENTIMETERS
import com.faire.proto.measurements.MassUnit.GRAMS
import com.faire.proto.measurements.Measurements
import com.faire.proto.product.SubmitProductBatchUpdateRequest
import com.faire.proto.product.SubmitProductBatchUpdateRequest.ProductOptionUpdate
import com.faire.proto.product.SubmitProductBatchUpdateRequest.ProductUpdate
import com.faire.proto.products.fulfillment.GetProductFulfillmentPreferencesRequest
import com.faire.scenario.TestScenarioRunner
import com.faire.taxonomy.toProductTaxonomyAttributeMultipleValues
import com.faire.taxonomy.toProductTaxonomyAttributeValues
import com.faire.test.RunJobs
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductApiBatchUpdateTest {

    @MiskTestModule
    private val module = Modules.override(
        TestCatalogsAppModule,
    ).with(FakeProductChangeSourceContextModule)

    @Inject
    private lateinit var productChangeSourceContext: FakeProductChangeSourceContext

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var makerEditorUserTesterFactory: MakerEditorUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var orderInventoryTestUtils: OrderInventoryTestUtils

    @Inject
    private lateinit var testScenarioFactory: BatchUpdateTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var adminUser: AdminUserTester
    private lateinit var products: List<Product>

    @BeforeEach
    fun setup() {
        productChangeSourceContext.reset()

        val testScenario = testScenarioRunner.setup(testScenarioFactory)

        brand = testScenario.brand
        brandUser = testScenario.brandUserTester
        adminUser = testScenario.adminUser
        products = testScenario.products

        // Reset again after setup to clear any change sources recorded by jobs that ran during
        // product creation (e.g. DescriptionRecommendationJob), so test bodies start with a clean slate.
        productChangeSourceContext.reset()
    }

    @Test
    @RunJobs
    fun `batch product update patches products`() {
        val product1 = products[0]
        val product2 = products[1]
        val product3 = products[2]
        val product4 = products[3]

        val taxonomyType = brandUser.getTaxonomyTypes().types.first()

        val prod1ShipDate = clock.currentDateTime().plusDays(10)
        val prod1OrderByDate = clock.currentDateTime().plusDays(8)
        val testAttributeValues = getTestAttributeValues()
        for (attributeValue in testAttributeValues) {
            serviceEventFixture.updateAttributeAndValuesToTaxonomyTypeMappings(
                taxonomyTypeTokens = listOf(taxonomyType.token!!.toToken()),
                attributeToken = attributeValue.attribute!!.token!!.toToken(),
                attributeValueTokens = attributeValue.values.map { it.token!!.toToken() },
            )
        }
        val seasonAttributeValues = testAttributeValues.first()
        val careInstructionsAttributeValues = testAttributeValues.last()

        assertThat(product1.productInformation.single().fieldName).isEqualTo(APPAREL_FABRIC_CONTENT)
        // Product information field is cleared by sending an empty string
        val prod1FabricContent = ProductInformation(APPAREL_FABRIC_CONTENT, "")
        val prod1FBIngredients = ProductInformation(FOOD_AND_BEVERAGE_INGREDIENTS, "Edible gold")
        val prod1BWIIngredients = ProductInformation(BEAUTY_AND_WELLNESS_INGREDIENTS, "Tangerine Rind, Vanilla")

        // product 1 - update all possible fields
        // product 2 - null all possible fields
        // product 3 - invalid update (product requirement violation)
        val request = SubmitProductBatchUpdateRequest(
            products = listOf(
                ProductUpdate(
                    token = product1.token,
                    madeInCountry = "FRA",
                    patchMadeInCountry = true,
                    taxonomyTypeToken = taxonomyType.token,
                    patchTaxonomyTypeToken = true,
                    makerBestSeller = true,
                    patchMakerBestSeller = true,
                    unitMultiplier = 2L,
                    patchUnitMultiplier = true,
                    allowSalesWhenOutOfStock = true,
                    patchAllowSalesWhenOutOfStock = true,
                    minOrderQuantity = 20L,
                    patchMinOrderQuantity = true,
                    name = "Product 1",
                    patchName = true,
                    description = "Description 1",
                    patchDescription = true,
                    preorderable = true,
                    patchPreorderable = true,
                    expectedShipDate = prod1ShipDate.millis,
                    patchExpectedShipDate = true,
                    expectedShipWindowDays = 5,
                    patchExpectedShipWindowDays = true,
                    orderByDate = prod1OrderByDate.millis,
                    patchOrderByDate = true,
                    options = listOf(
                        ProductOptionUpdate(
                            token = product1.options.single().token,
                            measurements = Measurements(
                                massUnit = GRAMS,
                                weight = 7.0,
                                distanceUnit = CENTIMETERS,
                                length = 6.0,
                                width = 5.0,
                                height = 4.0,
                            ),
                            patchMeasurements = true,
                            onHandUnits = 8L,
                            patchOnHandUnits = true,
                            brandCode = "My Brand Code",
                            patchBrandCode = true,
                            gtin = "12345670",
                            patchGtin = true,
                            tariffCode = "654321",
                            patchTariffCode = true,
                            prices = listOf(
                                ProductOption.Price(
                                    geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                                    retailPrice = moneyOf(18_00L, USD),
                                    wholesalePrice = moneyOf(9_00L, USD),
                                ),
                                ProductOption.Price(
                                    geoConstraint = GeoConstraint(country = ISO3166Alpha3.GBR),
                                    retailPrice = moneyOf(18_20L, CurrencyUnit.GBP),
                                    wholesalePrice = moneyOf(9_10L, CurrencyUnit.GBP),
                                ),
                            ),
                            patchPrices = true,
                            orderabilityType = ProductOption.OrderabilityType.PREORDER,
                            patchOrderabilityType = true,
                            expectedShipDate = prod1ShipDate.millis,
                            patchExpectedShipDate = true,
                            expectedShipWindowDays = 5,
                            patchExpectedShipWindowDays = true,
                            stopSellingAt = prod1OrderByDate.millis,
                            patchStopSellingAt = true,
                        ),
                    ),
                    productInformation = listOf(prod1FabricContent, prod1FBIngredients, prod1BWIIngredients),
                    patchProductInformation = true,
                    attributeValues = listOf(seasonAttributeValues, careInstructionsAttributeValues),
                    patchAttributeValues = true,
                ),
                ProductUpdate(
                    token = product2.token,
                    patchMadeInCountry = true,
                    options = listOf(
                        ProductOptionUpdate(
                            token = product2.options.single().token,
                            patchTariffCode = true,
                        ),
                    ),
                ),
                ProductUpdate(
                    token = product3.token,
                    unitMultiplier = 10,
                    patchUnitMultiplier = true,
                    minOrderQuantity = 3,
                    patchMinOrderQuantity = true,
                ),
                ProductUpdate(
                    token = product4.token,
                    patchPreorderable = true,
                    preorderable = true,
                    options = listOf(
                        ProductOptionUpdate(
                            token = product4.options.single().token,
                            orderabilityType = ProductOption.OrderabilityType.PREORDER,
                            patchOrderabilityType = true,
                            expectedShipDate = null,
                            patchExpectedShipDate = true,
                        ),
                    ),
                ),
            ),
        )

        val response = brandUser.submitBatchProductUpdate(request)
        assertThat(response.batchOperationToken).startsWith("bat_")
        assertThat(TestErrorAppender.takeLastMessage()).isNull()

        val batchOperationToken = response.batchOperationToken!!.toToken<BATCH_OPERATION>()
        with(brandUser.getStatus(batchOperationToken.id)) {
            assertThat(startedAt).isEqualTo(clock.currentDateTime().toIso8601())
            assertThat(completedAt).isEqualTo(clock.currentDateTime().toIso8601())
            assertThat(pendingItems).isEqualTo(0)
            assertThat(completedItems).isEqualTo(4)
            assertThat(failedItems).isEqualTo(2)
            assertThat(succeededItems).isEqualTo(2)
        }
        assertProductTaxonomyTypeStatus(product1.token!!, SPECIFIED_BY_BRAND)
        assertProductTaxonomyTypeStatus(product2.token!!, SPECIFIED_BY_BRAND)

        val results = brandUser.getBatchResults(batchOperationToken.id).results

        assertThat(results).hasSize(4)

        assertBatchResultSuccess(results.single { it.itemToken == product1.token })
        assertBatchResultSuccess(results.single { it.itemToken == product2.token })

        assertBatchResultError(
            results.single { it.itemToken == product3.token },
            "Product minimum order quantity must be a multiple of case size",
        )

        assertBatchResultError(
            results.single { it.itemToken == product4.token },
            "Product that is preorderable needs an expected ship date",
        )

        with(brandUser.getProduct(product1.token!!)) {
            assertThat(madeInCountry).isEqualTo("FRA")
            assertThat(taxonomyType.token).isEqualTo(taxonomyType.token)
            assertThat(taxonomyType.name).isEqualTo(taxonomyType.name)
            assertThat(makerBestSeller).isTrue()
            assertThat(unitMultiplier).isEqualTo(2L)
            assertThat(allowSalesWhenOutOfStock).isTrue()
            assertThat(minOrderQuantity).isEqualTo(20L)
            assertThat(name).isEqualTo("Product 1")
            assertThat(description).isEqualTo("Description 1")
            assertThat(preorderable).isTrue()
            assertThat(expectedShipDate).isEqualTo(prod1ShipDate.setTimeForPreorderDates().millis)
            assertThat(expectedShipWindowDays).isEqualTo(5)
            assertThat(orderByDate).isEqualTo(prod1OrderByDate.setTimeForPreorderDates().millis)
            // Product information field is cleared by sending an empty string
            assertThat(productInformation.single { it.fieldName == FOOD_AND_BEVERAGE_INGREDIENTS }.fieldContent)
                .isEqualTo("Edible gold")
            assertThat(productInformation.single { it.fieldName == BEAUTY_AND_WELLNESS_INGREDIENTS }.fieldContent)
                .isEqualTo("Tangerine Rind, Vanilla")
            assertThat(attributeValues.map { it.attribute!!.name }).containsExactlyInAnyOrder(
                ApparelAttributes.SEASON,
                ApparelAttributes.CARE_INSTRUCTIONS,
            )
            assertThat(attributeValues)
                .extracting<List<String>> { attributeValue -> attributeValue.values.map { it.value_!! } }
                .usingRecursiveComparison().ignoringCollectionOrder().isEqualTo(
                    listOf(
                        listOf(ApparelAttributes.SPRING_SUMMER),
                        listOf(ApparelAttributes.HAND_WASH, ApparelAttributes.MACHINE_WASH),
                    ),
                )

            assertThat(options.single().measurements).isEqualTo(
                Measurements(
                    massUnit = GRAMS,
                    weight = 7.0,
                    distanceUnit = CENTIMETERS,
                    length = 6.0,
                    width = 5.0,
                    height = 4.0,
                ),
            )
            assertThat(options.single().prices).containsExactlyInAnyOrder(
                ProductOption.Price(
                    geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                    retailPrice = moneyOf(18_00L, USD),
                    wholesalePrice = moneyOf(9_00L, USD),
                ),
                ProductOption.Price(
                    geoConstraint = GeoConstraint(country = ISO3166Alpha3.GBR),
                    retailPrice = moneyOf(18_20L, CurrencyUnit.GBP),
                    wholesalePrice = moneyOf(9_10L, CurrencyUnit.GBP),
                ),
            )
            assertThat(options.single().retailPrice).isEqualTo(moneyOf(18_00L, USD))
            assertThat(options.single().wholesalePrice).isEqualTo(moneyOf(9_00L, USD))
            assertThat(options.single().brandCode).isEqualTo("My Brand Code")
            assertThat(options.single().gtin).isEqualTo("12345670")
            assertThat(options.single().tariffCode).isEqualTo("654321")
        }
        val product1OptionToken = brandUser.getProduct(product1.token!!).options.single().token!!
        val optionInventories = brandUser.getOptionInventoriesByTokens(product1OptionToken)
        with(optionInventories.getValue(product1OptionToken)) {
            assertThat(onHandQuantity!!.quantity).isEqualTo(8L)
            assertThat(committedQuantity!!.quantity).isEqualTo(0)
            assertThat(availableQuantity!!.quantity).isEqualTo(8L)
        }

        with(brandUser.getProduct(product2.token!!)) {
            assertThat(madeInCountry).isNull()
            assertThat(options.single().tariffCode).isNull()
        }

        with(brandUser.getProduct(product3.token!!)) {
            assertThat(unitMultiplier).isEqualTo(1)
            assertThat(minOrderQuantity).isEqualTo(1)
        }

        with(brandUser.getProduct(product4.token!!)) {
            assertThat(preorderable).isFalse()
        }

        // Test unsetting attributes
        brandUser.submitBatchProductUpdate(
            request = SubmitProductBatchUpdateRequest(
                products = listOf(
                    ProductUpdate(
                        token = product1.token,
                        // Remove `SEASON` attribute
                        attributeValues = listOf(careInstructionsAttributeValues),
                        patchAttributeValues = true,
                    ),
                ),
            ),
        )

        assertThat(brandUser.getProduct(product1.token!!).attributeValues)
            .extracting<List<String>> { attributeValue -> attributeValue.values.map { it.value_!! } }
            .usingRecursiveComparison().ignoringCollectionOrder().isEqualTo(
                listOf(listOf(ApparelAttributes.HAND_WASH, ApparelAttributes.MACHINE_WASH)),
            )

        brandUser.submitBatchProductUpdate(
            request = SubmitProductBatchUpdateRequest(
                products = listOf(
                    ProductUpdate(
                        token = product1.token,
                        // Remove `CARE_INSTRUCTIONS` attribute
                        attributeValues = listOf(),
                        patchAttributeValues = true,
                    ),
                ),
            ),
        )

        assertThat(brandUser.getProduct(product1.token!!).attributeValues).isEmpty()
    }

    @Test
    @RunJobs
    fun `batch product update can clear a price`() {
        val product = productBuilderProvider.get()
            .setPrices(
                ProductOption.Price(
                    geoConstraint = GeoConstraint(country = USA.iso3166alpha3),
                    wholesalePrice = moneyOf(20_00L, USD),
                    retailPrice = moneyOf(40_00L, USD),
                ),
                ProductOption.Price(
                    geoConstraint = GeoConstraint(countryGroup = CountryGroup.EUROPEAN_UNION),
                    wholesalePrice = moneyOf(15_00L, CurrencyUnit.EUR),
                    retailPrice = moneyOf(30_00L, CurrencyUnit.EUR),
                ),
            ).build(brand)

        val request = SubmitProductBatchUpdateRequest(
            products = listOf(
                ProductUpdate(
                    token = product.token,
                    options = listOf(
                        ProductOptionUpdate(
                            token = product.options.single().token,
                            prices = listOf(
                                ProductOption.Price(
                                    geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                                    wholesalePrice = moneyOf(20_00L, USD),
                                    retailPrice = moneyOf(40_00L, USD),
                                ),
                            ),
                            patchPrices = true,
                        ),
                    ),
                ),
            ),
        )

        brandUser.submitBatchProductUpdate(request)

        with(brandUser.getProduct(product.token!!).options.single()) {
            assertThat(prices).containsExactly(
                ProductOption.Price(
                    geoConstraint = GeoConstraint(country = USA.iso3166alpha3),
                    wholesalePrice = moneyOf(20_00L, USD),
                    retailPrice = moneyOf(40_00L, USD),
                ),
            )
        }
    }

    @Test
    @RunJobs
    fun `enable MAKE_EDITOR role access to ProductApiBatchUpdate related apis`() {
        val makerEditorUser = makerEditorUserTesterFactory.create()
        val product = products[0]
        val request = SubmitProductBatchUpdateRequest(
            products = listOf(
                ProductUpdate(
                    token = product.token,
                ),
            ),
        )
        val response = makerEditorUser.submitBatchProductUpdate(
            brandToken = brand.token,
            request = request,
        )

        assertThat(makerEditorUser.getBatchResults(response.batchOperationToken!!).results).isNotNull()
    }

    @Test
    @RunJobs
    fun `batch product update uses on hand units`() {
        val product = products[0]
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        orderInventoryTestUtils.resetCommittedUnits(optionToken, 1L)

        with(brandUser.getOptionInventories().options.single { it.token == optionToken.id }) {
            assertThat(onHandQuantity!!.quantity).isEqualTo(1)
            assertThat(committedQuantity!!.quantity).isEqualTo(1)
            assertThat(availableQuantity!!.quantity).isEqualTo(0)
        }

        val request = SubmitProductBatchUpdateRequest(
            products = listOf(
                ProductUpdate(
                    token = product.token,
                    options = listOf(
                        ProductOptionUpdate(
                            token = optionToken.id,
                            onHandUnits = 28L,
                            patchOnHandUnits = true,
                        ),
                    ),
                ),
            ),
        )

        brandUser.submitBatchProductUpdate(request)
        with(brandUser.getOptionInventories().options.single { it.token == optionToken.id }) {
            assertThat(onHandQuantity!!.quantity).isEqualTo(28L)
            assertThat(committedQuantity!!.quantity).isEqualTo(1)
            assertThat(availableQuantity!!.quantity).isEqualTo(27L)
        }

        val untrackedRequest = SubmitProductBatchUpdateRequest(
            products = listOf(
                ProductUpdate(
                    token = product.token,
                    options = listOf(
                        ProductOptionUpdate(
                            token = optionToken.id,
                            onHandUnits = null,
                            patchOnHandUnits = true,
                        ),
                    ),
                ),
            ),
        )

        brandUser.submitBatchProductUpdate(untrackedRequest)
        with(brandUser.getOptionInventories().options.single { it.token == optionToken.id }) {
            assertThat(onHandQuantity!!.type).isEqualTo(InventoryQuantity.Type.UNTRACKED)
            assertThat(committedQuantity!!.quantity).isEqualTo(1)
            assertThat(availableQuantity!!.type).isEqualTo(InventoryQuantity.Type.UNTRACKED)
        }

        // Using available units field doesn't do anything
        val availableUnitsRequest = SubmitProductBatchUpdateRequest(
            products = listOf(
                ProductUpdate(
                    token = product.token,
                    options = listOf(
                        ProductOptionUpdate(
                            token = optionToken.id,
                            patchAvailableUnits = true,
                            availableUnits = 10L,
                        ),
                    ),
                ),
            ),
        )
        brandUser.submitBatchProductUpdate(availableUnitsRequest)
        with(brandUser.getOptionInventories().options.single { it.token == optionToken.id }) {
            assertThat(onHandQuantity!!.type).isEqualTo(InventoryQuantity.Type.UNTRACKED)
            assertThat(committedQuantity!!.quantity).isEqualTo(1)
            assertThat(availableQuantity!!.type).isEqualTo(InventoryQuantity.Type.UNTRACKED)
        }
    }

    @Test
    @RunJobs
    fun `batch backordered ats product update cannot be converted to preorder`() {
        val product = productBuilderProvider.get()
            .setBackorderedUntilDate(clock.currentTimeMillis() + 100000)
            .build(brand)

        val request = SubmitProductBatchUpdateRequest(
            products = listOf(
                ProductUpdate(
                    token = product.token,
                    patchPreorderable = true,
                    preorderable = true,
                    options = listOf(
                        ProductOptionUpdate(
                            token = product.options.single().token,
                            orderabilityType = ProductOption.OrderabilityType.PREORDER,
                            patchOrderabilityType = true,
                        ),
                    ),
                ),
            ),
        )

        val response = brandUser.submitBatchProductUpdate(request)
        val results = brandUser.getBatchResults(response.batchOperationToken!!).results

        assertBatchResultError(results.single(), "Product that is preorderable cannot be backordered")
    }

    @Test
    @RunJobs
    fun `variant attributes can be set via bulk update`() {
        val product = productBuilderProvider.get()
            .build(brand)

        val colorResponse = adminUser.createTaxonomyAttributeValues(
            attributeName = "Color",
            attributeValues = listOf("Red", "Green", "Blue"),
        )
        val attribute = colorResponse.first
        val attributeValues = colorResponse.second
        val redAttributeValue = attributeValues[0]
        val greenAttributeValue = attributeValues[1]
        val blueAttributeValue = attributeValues[2]

        serviceEventFixture.updateAttributeAndValuesToTaxonomyTypeMappings(
            taxonomyTypeTokens = listOf(product.taxonomyType!!.token!!.toToken()),
            attributeToken = attribute.token!!.toToken(),
            attributeValueTokens = attributeValues.map { it.token!!.toToken() },
        )

        val request = SubmitProductBatchUpdateRequest(
            products = listOf(
                ProductUpdate(
                    token = product.token,
                    patchVariationAttributeValues = true,
                    variationAttributeValues = listOf(
                        ProductVariationMapTaxonomyAttributes(
                            productVariationName = "colour",
                            taxonomyAttribute = ProductTaxonomyAttribute(
                                token = attribute.token,
                            ),
                            variationValuesAndAttributeValues = listOf(
                                ProductVariationValueTaxonomyAttributeValues(
                                    productVariationValue = "red",
                                    taxonomyAttributeValues = listOf(
                                        ProductTaxonomyAttributeValue(
                                            redAttributeValue.token!!,
                                        ),
                                        ProductTaxonomyAttributeValue(
                                            greenAttributeValue.token!!,
                                        ),
                                    ),
                                ),
                            ),
                        ),
                        ProductVariationMapTaxonomyAttributes(
                            productVariationName = "colour",
                            taxonomyAttribute = ProductTaxonomyAttribute(
                                token = attribute.token,
                            ),
                            variationValuesAndAttributeValues = listOf(
                                ProductVariationValueTaxonomyAttributeValues(
                                    productVariationValue = "blue",
                                    taxonomyAttributeValues = listOf(
                                        ProductTaxonomyAttributeValue(
                                            blueAttributeValue.token!!,
                                        ),
                                    ),
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )

        val response = brandUser.submitBatchProductUpdate(request)
        val results = brandUser.getBatchResults(response.batchOperationToken!!).results

        assertBatchResultSuccess(results.single())

        val variantAttributes = brandUser.getProductsVariationAttributes(product.token!!.toToken())
            .productResults
            .single()
            .variationAttributes

        assertThat(variantAttributes)
            .hasSize(1)
            .allMatch { it.productVariationName == "colour" && it.taxonomyAttribute?.token == attribute.token }

        with(variantAttributes.flatMap { it.variationValuesAndAttributeValues }) {
            assertThat(this).hasSize(2)
            assertThat(this.map { entry -> entry.productVariationValue to entry.taxonomyAttributeValues.map { it.token } })
                .usingRecursiveComparison().ignoringCollectionOrder().isEqualTo(
                    listOf(
                        "red" to listOf(redAttributeValue.token!!, greenAttributeValue.token!!),
                        "blue" to listOf(blueAttributeValue.token!!),
                    ),
                )
        }
    }

    @Test
    @RunJobs
    fun `variant attributes can't be deleted via bulk update`() {
        val product = productBuilderProvider.get()
            .build(brand)

        val colorResponse = adminUser.createTaxonomyAttributeValues(
            attributeName = "Color",
            attributeValues = listOf("Red", "Green", "Blue"),
        )

        val attribute = colorResponse.first
        val attributeValues = colorResponse.second
        val redAttributeValue = attributeValues[0]
        val greenAttributeValue = attributeValues[1]

        serviceEventFixture.updateAttributeAndValuesToTaxonomyTypeMappings(
            taxonomyTypeTokens = listOf(product.taxonomyType!!.token!!.toToken()),
            attributeToken = attribute.token!!.toToken(),
            attributeValueTokens = attributeValues.map { it.token!!.toToken() },
        )

        brandUser.updateProductVariationAttributes(
            product.token!!.toToken(),
            listOf(
                ProductVariationMapTaxonomyAttributes(
                    productVariationName = "colour",
                    taxonomyAttribute = ProductTaxonomyAttribute(
                        token = attribute.token,
                    ),
                    variationValuesAndAttributeValues = listOf(
                        ProductVariationValueTaxonomyAttributeValues(
                            productVariationValue = "red",
                            taxonomyAttributeValues = listOf(
                                ProductTaxonomyAttributeValue(
                                    token = redAttributeValue.token!!,
                                ),
                                ProductTaxonomyAttributeValue(
                                    token = greenAttributeValue.token!!,
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )

        assertThatThrownBy {
            brandUser.submitBatchProductUpdate(
                SubmitProductBatchUpdateRequest(
                    products = listOf(
                        ProductUpdate(
                            token = product.token,
                            patchVariationAttributeValues = true,
                            /**
                             * An empty list isn't supported when patching variation attribute values
                             */
                            variationAttributeValues = listOf(),
                        ),
                    ),
                ),
            )
        }.isBadRequest().hasMessageContaining("variationAttributeValues cannot be null when patching")

        val response = brandUser.submitBatchProductUpdate(
            SubmitProductBatchUpdateRequest(
                products = listOf(
                    ProductUpdate(
                        token = product.token,
                        patchVariationAttributeValues = false,
                        variationAttributeValues = listOf(),
                    ),
                ),
            ),
        )

        val results = brandUser.getBatchResults(response.batchOperationToken!!).results

        assertBatchResultSuccess(results.single())

        val variantAttributes = brandUser.getProductsVariationAttributes(product.token!!.toToken())
            .productResults
            .single()
            .variationAttributes

        assertThat(variantAttributes)
            .hasSize(1)
            .allMatch { it.productVariationName == "colour" && it.taxonomyAttribute?.token == attribute.token }

        with(variantAttributes.flatMap { it.variationValuesAndAttributeValues }) {
            assertThat(this).hasSize(1)
            assertThat(this.map { it.productVariationValue to it.taxonomyAttributeValues.map { it.token } })
                .usingRecursiveComparison().ignoringCollectionOrder().isEqualTo(
                    listOf(
                        "red" to listOf(redAttributeValue.token!!, greenAttributeValue.token!!),
                    ),
                )
        }
    }

    @Test
    @RunJobs
    fun `product name and description don't change when a BPO batch-updates an unrelated field on a French brand's product`() {
        val brand = brandBuilderProvider.get().build(catalogLocaleKey = FRENCH)
        val brandUser = brandUserTesterFactory.signUp(brand, localeKey = FRENCH)
        val product = productBuilderProvider.get()
            .setName("Produit 1")
            .setDescription("Description 1")
            .addVariations("Couleur", "Blanc", "Noir")
            .build(brand)

        val request = SubmitProductBatchUpdateRequest(
            products = listOf(
                ProductUpdate(
                    token = product.token,
                    patchPreorderable = true,
                    preorderable = true,
                    patchExpectedShipDate = true,
                    expectedShipDate = clock.currentDateTime().plusMonths(1).millis,
                    options = listOf(
                        ProductOptionUpdate(
                            token = product.options.first().token,
                            orderabilityType = ProductOption.OrderabilityType.PREORDER,
                            patchOrderabilityType = true,
                            expectedShipDate = clock.currentDateTime().plusMonths(1).millis,
                            patchExpectedShipDate = true,
                        ),
                    ),
                ),
            ),
        )

        val bpo = makerEditorUserTesterFactory.create()
        bpo.submitBatchProductUpdate(brand.token, request)

        val updatedProduct = brandUser.getProduct(product.token!!)
        with(updatedProduct) {
            assertThat(preorderable).isTrue()
            assertThat(expectedShipDate).isEqualTo(
                clock.currentDateTime().plusMonths(1).setTimeForPreorderDates().millis,
            )

            assertThat(name).isEqualTo("Produit 1")
            assertThat(description).isEqualTo("Description 1")

            val variation = variationMap!!.entries.single()
            assertThat(variation.name).isEqualTo("Couleur")
            assertThat(variation.entryValues.map { it.value_ }).containsExactlyInAnyOrder("Blanc", "Noir")

            assertThat(options.map { it.displayName }).containsExactlyInAnyOrder("Blanc", "Noir")
        }
    }

    @Test
    @RunJobs
    fun `can patch GTIN to null`() {
        val product = products[0]
        val productWithGtin = brandUser.updateProduct(
            product.toBrandProductUpdate().copy(
                options = product.options.map { it.toBrandProductOptionUpdate() }.map { it.copy(gtin = "12345670") },
            ),
        )

        assertThat(productWithGtin.product!!.options.single().gtin).isEqualTo("12345670")

        val batchUpdateRequest = SubmitProductBatchUpdateRequest(
            products = listOf(
                ProductUpdate(
                    token = product.token,
                    options = listOf(
                        ProductOptionUpdate(
                            token = product.options.single().token,
                            patchGtin = true,
                            gtin = null,
                        ),
                    ),
                ),
            ),
        )
        brandUser.submitBatchProductUpdate(batchUpdateRequest)

        assertThat(brandUser.getProduct(product.token!!).options.single().gtin).isNull()
    }

    @Test
    @RunJobs
    fun `can patch multiple fulfillment barcodes`() {
        val product = products[0]
        val optionToken = product.options.single().token!!

        val batchUpdateRequest = SubmitProductBatchUpdateRequest(
            products = listOf(
                ProductUpdate(
                    token = product.token,
                    options = listOf(
                        ProductOptionUpdate(
                            token = optionToken,
                            patchFulfillmentBarcodes = true,
                            fulfillmentBarcodes = listOf("Fulfillment_Barcode_1", "Fulfillment_Barcode_2"),
                        ),
                    ),
                ),
            ),
        )
        brandUser.submitBatchProductUpdate(batchUpdateRequest)

        assertThat(getFulfillmentBarcodes(optionToken))
            .containsExactlyInAnyOrder("Fulfillment_Barcode_1", "Fulfillment_Barcode_2")
    }

    @Test
    @RunJobs
    fun `can clear fulfillment barcodes by patching an empty list`() {
        val product = products[0]
        val optionToken = product.options.single().token!!
        val setRequest = SubmitProductBatchUpdateRequest(
            products = listOf(
                ProductUpdate(
                    token = product.token,
                    options = listOf(
                        ProductOptionUpdate(
                            token = optionToken,
                            patchFulfillmentBarcodes = true,
                            fulfillmentBarcodes = listOf("Fulfillment_Barcode_1", "Fulfillment_Barcode_2"),
                        ),
                    ),
                ),
            ),
        )
        brandUser.submitBatchProductUpdate(setRequest)

        val clearRequest = SubmitProductBatchUpdateRequest(
            products = listOf(
                ProductUpdate(
                    token = product.token,
                    options = listOf(
                        ProductOptionUpdate(
                            token = optionToken,
                            patchFulfillmentBarcodes = true,
                        ),
                    ),
                ),
            ),
        )
        brandUser.submitBatchProductUpdate(clearRequest)

        assertThat(getFulfillmentBarcodes(optionToken)).isEmpty()
    }

    private fun getFulfillmentBarcodes(optionToken: String): List<String> {
        return brandUser.getProductFulfillmentPreferences(
            brandToken = brand.token,
            request = GetProductFulfillmentPreferencesRequest(productOptionTokens = listOf(optionToken)),
        ).fulfillmentPreferencesByOptionToken.getValue(optionToken).fulfillmentBarcodes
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

    private fun assertProductTaxonomyTypeStatus(productToken: String, status: Status?) {
        transactor.callPrimaryReadOnly { session ->
            val productTaxonomyTypeSource = session
                .createYawnCriteria(DbCatalogProductTaxonomyTypeSourceTable) { productTaxonomyTypeSource ->
                    addEq(productTaxonomyTypeSource.productToken, productToken.toToken<PRODUCT>())
                }
                .uniqueResult()

            if (status == null) {
                assertThat(productTaxonomyTypeSource).isNull()
            } else {
                assertThat(productTaxonomyTypeSource?.status).isEqualTo(status)
            }
        }
    }

    private fun assertBatchResultError(
        batchOperationItem: BatchOperationItem,
        errorMessage: String,
        expectedCompletedAt: String = clock.currentDateTime().toIso8601(),
    ) {
        with(batchOperationItem) {
            assertThat(this.completedAt).isEqualTo(expectedCompletedAt)
            assertThat(resultUrl).isNull()
            assertThat(this.errorMessage).isEqualTo(errorMessage)
        }
    }

    private fun assertBatchResultSuccess(
        batchOperationItem: BatchOperationItem,
        expectedCompletedAt: String = clock.currentDateTime().toIso8601(),
    ) {
        with(batchOperationItem) {
            assertThat(this.completedAt).isEqualTo(expectedCompletedAt)
            assertThat(resultUrl).isNotEmpty()
            assertThat(this.errorMessage).isNull()
        }
    }

    @Test
    @RunJobs
    fun `batch product update can set and clear backorderedUntilDate`() {
        val product = products[0]
        val backorderDate = clock.currentDateTime().plusDays(7)

        // Set backorderedUntilDate
        val setRequest = SubmitProductBatchUpdateRequest(
            products = listOf(
                ProductUpdate(
                    token = product.token,
                    options = listOf(
                        ProductOptionUpdate(
                            token = product.options.single().token,
                            backorderedUntilDate = backorderDate.millis,
                            patchBackorderedUntilDate = true,
                        ),
                    ),
                ),
            ),
        )
        brandUser.submitBatchProductUpdate(setRequest)

        with(brandUser.getProduct(product.token!!)) {
            assertThat(options.single().backorderedUntilDate)
                .isEqualTo(backorderDate.millis)
        }

        // Clear backorderedUntilDate
        val clearRequest = SubmitProductBatchUpdateRequest(
            products = listOf(
                ProductUpdate(
                    token = product.token,
                    options = listOf(
                        ProductOptionUpdate(
                            token = product.options.single().token,
                            backorderedUntilDate = null,
                            patchBackorderedUntilDate = true,
                        ),
                    ),
                ),
            ),
        )
        brandUser.submitBatchProductUpdate(clearRequest)

        with(brandUser.getProduct(product.token!!)) {
            assertThat(options.single().backorderedUntilDate).isNull()
        }
    }

    @Test
    @RunJobs
    fun `batch product update with inventory passes changeSource to resetInventoryUnits`() {
        val product = products.first()
        val productOption = product.options.first()

        // Submit batch update with inventory change
        brandUser.submitBatchProductUpdate(
            request = SubmitProductBatchUpdateRequest(
                products = listOf(
                    ProductUpdate(
                        token = product.token,
                        patchDescription = true,
                        description = "Updated description",
                        options = listOf(
                            ProductOptionUpdate(
                                token = productOption.token,
                                patchOnHandUnits = true,
                                onHandUnits = 25L, // Inventory change triggers resetInventoryUnits
                            ),
                        ),
                    ),
                ),
            ),
        )

        // Verify that changeSource was set properly during resetInventoryUnits call
        // The changeSource should be set and then cleared after the operation
        val recordedChangeSources = productChangeSourceContext.changeSourcesSet
        assertThat(recordedChangeSources).isNotEmpty()

        // Find the ProductCreationSource that was set (filtering out nulls from clear() calls)
        val changeSourceSet = recordedChangeSources.firstOrNull { it != null }
        assertThat(changeSourceSet).isNotNull()

        // Verify the changeSource has the expected values for a batch update
        with(changeSourceSet!!) {
            assertThat(createdWith).isEqualTo(Product.CreatedWith.BULK_PRODUCT_EDITOR)
            assertThat(createdBy).isEqualTo(Product.CreatedBy.BRAND)
        }
    }
}
