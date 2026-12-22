package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.api.InventoryQuantityReader
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.search.CatalogsElasticsearchTestHelper
import com.faire.catalogs.products.search.TestCatalogsRealElasticsearchWithRealIndexerModule
import com.faire.catalogs.products.service.ProductBrandAvailabilityManager
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.inventory.updateOnHandInventory
import com.faire.catalogs.test.inventory.updateOnHandInventoryForProduct
import com.faire.catalogs.test.product.build
import com.faire.catalogs.test_scenario.CatalogsPrepackTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.isFakeProductOptionToken
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.prepack.isPublished
import com.faire.product.PrePackProductBuilder
import com.faire.product.ProductBuilder
import com.faire.product.blueOption
import com.faire.product.getOptionByName
import com.faire.product.greenOption
import com.faire.product.redOption
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.isQuantity
import com.faire.products.inventory.isUntracked
import com.faire.proto.data.Product
import com.faire.proto.data.Product.BrandAvailability.IN_STOCK
import com.faire.proto.data.Product.BrandAvailability.OUT_OF_STOCK
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.UpsertProductPrepackSettingsRequest
import com.faire.scenario.TestScenarioRunner
import com.faire.vendor.elastic.elasticsearch.CoreTestElasticsearchIndexCreationModule
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductBrandAvailabilityTest {

    @MiskTestModule
    private val module = Modules.combine(
        CoreTestElasticsearchIndexCreationModule,
        Modules.override(TestCatalogsAppModule).with(TestCatalogsRealElasticsearchWithRealIndexerModule),
    )

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var inventoryQuantityReader: InventoryQuantityReader

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var productBrandAvailabilityManager: ProductBrandAvailabilityManager

    @Inject
    private lateinit var prePackProductBuilderProvider: Provider<PrePackProductBuilder>

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var prepackTestScenarioFactory: CatalogsPrepackTestScenario.Factory

    @Inject
    private lateinit var elasticsearchTestHelper: CatalogsElasticsearchTestHelper

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var prepackProduct: Product
    private lateinit var prepackCollection: ProductCollection

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(prepackTestScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUser
        prepackProduct = testScenario.prepackProduct
        prepackCollection = testScenario.prepackCollection
    }

    @Test
    fun `verify brand can change inventory`() {
        val minOrderQuantity = InventoryQuantity.Quantity.get(4L)
        val product = productBuilderProvider.get()
            .setUnitMultiplier(2L)
            .setMinOrderQuantity(minOrderQuantity.quantity)
            .build(brand)

        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        transactor.callPrimaryReadOnly { session ->
            val quantities = inventoryQuantityReader.getQuantitiesInSession(session, setOf(optionToken))
            assertThat(quantities.getValue(optionToken).onHand).isUntracked()
        }

        val updatedQuantity = InventoryQuantity.Quantity.get(10L)
        brandUser.updateOnHandInventory(product, updatedQuantity.quantity)

        transactor.callPrimaryReadOnly { session ->
            val quantities = inventoryQuantityReader.getQuantitiesInSession(session, setOf(optionToken))
            assertThat(quantities.getValue(optionToken).onHand).isEqualTo(updatedQuantity)
        }
    }

    @Test
    fun `availability for product without variations`() {
        var product = productBuilderProvider.get()
            .setUnitMultiplier(2L)
            .setMinOrderQuantity(4L)
            .build(brand)

        product = brandUser.getProduct(product.token!!)
        assertThat(product.options.single().availableQuantity).isUntracked()
        assertAvailabilityForProductWithoutVariations(product, IN_STOCK)

        product = brandUser.updateOnHandInventory(product, 4L).product!!

        assertThat(product.options.single().availableQuantity).isQuantity(4L)
        assertAvailabilityForProductWithoutVariations(product, IN_STOCK)

        product = brandUser.updateOnHandInventory(product, 3L).product!!

        assertThat(product.options.single().availableQuantity).isQuantity(3L)
        assertAvailabilityForProductWithoutVariations(product, OUT_OF_STOCK)

        val backorderedDate = clock.currentDateTime().plusDays(7).millis
        product = brandUser.updateProduct(
            product.copy(
                backorderedUntilDate = backorderedDate,
                options = listOf(
                    product.options.single().copy(
                        backorderedUntilDate = backorderedDate,
                        availableUnits = 8L,
                    ),
                ),
            ),
        ).product!!

        with(product.options.single()) {
            assertThat(backorderedUntilDate).isEqualTo(backorderedDate)
            assertThat(availableQuantity).isQuantity(8L)
        }
        assertThat(product.backorderedUntilDate).isEqualTo(backorderedDate)
        assertAvailabilityForProductWithoutVariations(product, OUT_OF_STOCK)
    }

    @Test
    fun `update availability for regular product with multiple options`() {
        var product = productBuilderProvider.get()
            .setUnitMultiplier(2L)
            .setMinOrderQuantity(4L)
            .addVariations("colour", "red", "blue")
            .build(brand)

        brandUser.updateOnHandInventoryForProduct(product, mapOf("red" to 0L))
        product = brandUser.getProduct(product.token!!)

        assertThat(product.redOption().availableQuantity).isQuantity(0L)
        assertThat(product.blueOption().availableQuantity).isUntracked()
        assertAvailabilityForProductWithVariations(
            product = product,
            productAvailability = IN_STOCK,
            variationNameToAvailability = mapOf("red" to OUT_OF_STOCK, "blue" to IN_STOCK),
        )

        brandUser.updateOnHandInventoryForProduct(product, mapOf("blue" to 1L))
        product = brandUser.getProduct(product.token!!)

        assertThat(product.redOption().availableQuantity).isQuantity(0L)
        assertThat(product.blueOption().availableQuantity).isQuantity(1)
        assertAvailabilityForProductWithVariations(
            product = product,
            productAvailability = OUT_OF_STOCK,
            variationNameToAvailability = mapOf("red" to OUT_OF_STOCK, "blue" to OUT_OF_STOCK),
        )

        val backorderedDate = clock.currentDateTime().plusDays(7).millis
        product = brandUser.updateProduct(
            product.copy(
                options = listOf(
                    product.redOption().copy(availableUnits = 12L),
                    product.blueOption().copy(
                        backorderedUntilDate = backorderedDate,
                        availableUnits = 8L,
                    ),
                ),
            ),
        ).product!!

        with(product.redOption()) {
            assertThat(backorderedUntilDate).isNull()
            assertThat(availableQuantity).isQuantity(12L)
        }
        with(product.blueOption()) {
            assertThat(backorderedUntilDate).isEqualTo(backorderedDate)
            assertThat(availableQuantity).isQuantity(8L)
        }
        assertThat(product.backorderedUntilDate).isNull()
        assertAvailabilityForProductWithVariations(
            product = product,
            productAvailability = IN_STOCK,
            variationNameToAvailability = mapOf("red" to IN_STOCK, "blue" to OUT_OF_STOCK),
        )

        // Add new in stock option to out of stock product
        product = brandUser.updateProduct(
            product.copy(
                variationMap = ProductVariationMap(
                    listOf(
                        ProductVariationMap.Entry("colour", listOf("red", "blue", "green")),
                    ),
                ),
                options = listOf(
                    product.redOption().copy(availableUnits = 1L),
                    product.blueOption(),
                    ProductOption(
                        lifecycleState = Product.LifecycleState.PUBLISHED,
                        availableUnits = 10L,
                        variations = listOf(ProductVariation("colour", "green")),
                        wholesalePriceCents = 10_00L,
                        retailPriceCents = 20_00L,
                    ),
                ),
            ),
        ).product!!

        assertThat(product.greenOption().availableQuantity).isQuantity(10L)
        assertAvailabilityForProductWithVariations(
            product = product,
            productAvailability = IN_STOCK,
            variationNameToAvailability = mapOf("red" to OUT_OF_STOCK, "blue" to OUT_OF_STOCK, "green" to IN_STOCK),
        )

        // Create new product with all options out of stock
        val product2 = brandUser.createProduct(
            product.copy(
                token = null,
                options = listOf(
                    product.redOption().copy(availableUnits = 0L),
                    product.blueOption().copy(availableUnits = 0L),
                ),
            ),
        ).product!!

        assertAvailabilityForProductWithVariations(
            product = product2,
            productAvailability = OUT_OF_STOCK,
            variationNameToAvailability = mapOf("red" to OUT_OF_STOCK, "blue" to OUT_OF_STOCK),
        )
    }

    @Test
    fun `availability for product sold via open sizing`() {
        var product = productBuilderProvider.get()
            .setName("Sky Blue Jeans")
            .setPerStyleMinOrderQuantity(3L)
            .setUnitMultiplier(1L)
            .withVariations(
                listOf(
                    ProductVariation("color", "red"),
                    ProductVariation("color", "blue"),
                    ProductVariation("size", "small"),
                    ProductVariation("size", "large"),
                ),
            )
            .build(brand)

        brandUser.updateOnHandInventoryForProduct(
            product,
            mapOf(
                "red / small" to 2L,
                "red / large" to 2L,
                "blue / small" to 2L,
                "blue / large" to 2L,
            ),
        )

        product = brandUser.getProduct(product.token!!)
        assertThat(product.brandAvailability).isEqualTo(IN_STOCK)
        assertThat(product.options).allMatch { it.brandAvailability == IN_STOCK }

        brandUser.updateOnHandInventoryForProduct(
            product,
            mapOf(
                "red / small" to 0L,
                "red / large" to 4L,
                "blue / small" to 0L,
                "blue / large" to 1L,
            ),
        )

        product = brandUser.getProduct(product.token!!)
        assertAvailabilityForProductWithVariations(
            product = product,
            productAvailability = IN_STOCK,
            variationNameToAvailability = mapOf(
                "red / small" to OUT_OF_STOCK,
                "red / large" to IN_STOCK,
                "blue / small" to OUT_OF_STOCK,
                "blue / large" to OUT_OF_STOCK,
            ),
        )

        val restockDate = clock.currentDateTime().plusDays(7).millis
        product = brandUser.updateProduct(
            product.copy(
                options = listOf(
                    product.getOptionByName("red / small"),
                    product.getOptionByName("red / large").copy(
                        backorderedUntilDate = restockDate,
                        state = Product.State.SALES_PAUSED,
                    ),
                    product.getOptionByName("blue / small"),
                    product.getOptionByName("blue / large"),
                ),
            ),
        ).product!!

        assertThat(product.brandAvailability).isEqualTo(OUT_OF_STOCK)
        assertThat(product.options).allMatch { it.brandAvailability == OUT_OF_STOCK }
    }

    @Test
    fun `availability for product sold via pre-packs`() {
        // PrepackManager seeds every new prepack product with enableOpenSizingForUnpublishedPrePacks = false, which
        // makes options of an unsellable prepack unsellable. This test covers the inventory-driven availability of
        // the individual options after the prepack runs out of stock, so opt into open sizing to keep them
        // individually sellable. The exclusion path has its own case below.
        enableOpenSizingForUnpublishedPrepacks(prepackProduct.token!!.toToken())

        assertThat(prepackCollection.isPublished()).isTrue()
        assertThat(prepackProduct.brandAvailability).isEqualTo(IN_STOCK)
        assertThat(prepackProduct.options).allMatch { it.brandAvailability == IN_STOCK }

        brandUser.updateOnHandInventoryForProduct(prepackProduct, mapOf("L" to 1L))
        prepackProduct = brandUser.updateProduct(
            prepackProduct.copy(
                unitMultiplier = 1L,
                minOrderQuantity = 1L,
            ),
        ).product!!

        prepackCollection = brandUser.getProductResponse(
            prepackProduct.token!!,
            includeInactivePrepacks = true,
        ).prePacks.values.single()

        assertThat(prepackCollection.isPublished()).isTrue()

        assertThat(prepackProduct.brandAvailability).isEqualTo(IN_STOCK)
        assertThat(prepackProduct.options).allMatch { it.brandAvailability == IN_STOCK }

        prepackProduct = brandUser.updateProduct(
            prepackProduct.copy(
                unitMultiplier = 2L,
                minOrderQuantity = 2L,
            ),
        ).product!!

        assertAvailabilityForProductWithVariations(
            product = prepackProduct,
            productAvailability = IN_STOCK,
            variationNameToAvailability = mapOf(
                "S" to IN_STOCK,
                "M" to IN_STOCK,
                "L" to OUT_OF_STOCK,
                "XL" to IN_STOCK,
            ),
        )

        brandUser.updateOnHandInventoryForProduct(prepackProduct, mapOf("S" to 1L, "M" to 1L, "XL" to 1L))
        prepackProduct = brandUser.getProduct(prepackProduct.token!!)
        assertThat(prepackProduct.brandAvailability).isEqualTo(OUT_OF_STOCK)
        assertThat(prepackProduct.options).allMatch { it.brandAvailability == OUT_OF_STOCK }
    }

    @Test
    fun `availability for product sold via pre-packs and open sizing`() {
        var product = productBuilderProvider.get()
            .setName("Sky Blue Jeans")
            .setPerStyleMinOrderQuantity(3L)
            .setUnitMultiplier(1L)
            .withVariations(
                listOf(
                    ProductVariation("color", "red"),
                    ProductVariation("color", "blue"),
                    ProductVariation("size", "S"),
                    ProductVariation("size", "M"),
                    ProductVariation("size", "L"),
                ),
            )
            .build(brand)
        prePackProductBuilderProvider.get()
            .fromProduct(product)
            .setPackName("Red Jeans Pack")
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 1))
            .build(brandUser, otherVariations = mapOf("color" to "blue"))
            .second

        // This test asserts the open-sizing fallback once the prepack runs out of stock, so it needs the setting
        // that permits it; PrepackManager seeds new prepack products with it off.
        enableOpenSizingForUnpublishedPrepacks(product.token!!.toToken())

        elasticsearchTestHelper.indexProducts(listOf(product))

        val response = brandUser.searchEligibleProducts(
            query = "Jeans",
            mergePrePacksIntoOptions = true,
        )

        with(response.results.single().optionDetails) {
            assertThat(single { it.productOptionToken!!.isFakeProductOptionToken() }.name)
                .contains("1–2–1; S–L")
            assertThat(filter { !it.productOptionToken!!.isFakeProductOptionToken() }.map { it.name })
                .containsExactlyInAnyOrder("red / S", "red / M", "red / L")
        }

        brandUser.updateOnHandInventoryForProduct(
            product,
            mapOf(
                "red / S" to 1L,
                "red / M" to 2L,
                "red / L" to 1L,
                "blue / S" to 1L,
                "blue / M" to 1L,
                "blue / L" to 4L,
            ),
        )
        product = brandUser.getProduct(product.token!!)
        assertThat(product.brandAvailability).isEqualTo(IN_STOCK)
        assertThat(product.options).allMatch { it.brandAvailability == IN_STOCK }
        brandUser.updateOnHandInventoryForProduct(product, mapOf("red / M" to 1L))

        // Fall back on open sizing when the prepack is out of stock
        val productResponse = brandUser.getProductResponse(product.token!!, includeInactivePrepacks = true)
        assertThat(productResponse.prePacks.values.single().isPublished()).isTrue()

        product = brandUser.getProduct(product.token!!)
        assertThat(product.brandAvailability).isEqualTo(IN_STOCK)
        assertThat(product.options).allMatch { it.brandAvailability == IN_STOCK }

        brandUser.updateOnHandInventoryForProduct(
            product,
            mapOf(
                "red / S" to 0L,
                "blue / S" to 0L,
            ),
        )
        product = brandUser.getProduct(product.token!!)
        assertAvailabilityForProductWithVariations(
            product = product,
            productAvailability = IN_STOCK,
            variationNameToAvailability = mapOf(
                "red / S" to OUT_OF_STOCK,
                "red / M" to IN_STOCK,
                "red / L" to IN_STOCK,
                "blue / S" to OUT_OF_STOCK,
                "blue / M" to IN_STOCK,
                "blue / L" to IN_STOCK,
            ),
        )
    }

    @Test
    fun `out-of-stock prepack options are OUT_OF_STOCK when open sizing for unpublished prepacks is off`() {
        // PrepackManager already seeded this product with enableOpenSizingForUnpublishedPrePacks = false.
        assertThat(prepackCollection.isPublished()).isTrue()
        assertThat(prepackProduct.options).allMatch { it.brandAvailability == IN_STOCK }

        // Run the prepack out of stock (same sequence as the test above). With open sizing off its options are not
        // individually sellable, so tile availability must agree with the PDP and report them out of stock rather
        // than falling back to raw inventory.
        runPrepackOutOfStock()

        prepackProduct = brandUser.getProduct(prepackProduct.token!!)
        assertThat(prepackProduct.options).allMatch { it.brandAvailability == OUT_OF_STOCK }
        assertThat(prepackProduct.brandAvailability).isEqualTo(OUT_OF_STOCK)
    }

    @Test
    fun `flipping open sizing for unpublished prepacks recomputes stored availability`() {
        runPrepackOutOfStock()

        // Unsellable prepack with open sizing off (the seeded default) -> excluded.
        assertThat(brandUser.getProduct(prepackProduct.token!!).options)
            .allMatch { it.brandAvailability == OUT_OF_STOCK }

        // Flipping the setting must recompute on its own, with no other product/prepack/inventory write.
        enableOpenSizingForUnpublishedPrepacks(prepackProduct.token!!.toToken())

        assertThat(brandUser.getProduct(prepackProduct.token!!).options)
            .allMatch { it.brandAvailability == IN_STOCK }
    }

    /** Drops "L" inventory below the pack ratio and shrinks the case; the prepack stays PUBLISHED but out of stock. */
    private fun runPrepackOutOfStock() {
        brandUser.updateOnHandInventoryForProduct(prepackProduct, mapOf("L" to 1L))
        prepackProduct = brandUser.updateProduct(
            prepackProduct.copy(unitMultiplier = 1L, minOrderQuantity = 1L),
        ).product!!

        val productResponse = brandUser.getProductResponse(prepackProduct.token!!, includeInactivePrepacks = true)
        assertThat(productResponse.prePacks.values.single().isPublished()).isTrue()
    }

    private fun enableOpenSizingForUnpublishedPrepacks(productToken: Token<PRODUCT>) {
        brandUser.upsertProductPrepackSettings(
            brandToken = brand.token,
            productToken = productToken,
            request = UpsertProductPrepackSettingsRequest(enableOpenSizingForUnpublishedPrePacks = true),
        )
    }

    private fun assertAvailabilityForProductWithoutVariations(
        product: Product,
        availability: Product.BrandAvailability,
    ) {
        assertThat(product.options.single().brandAvailability).isEqualTo(availability)
        assertThat(product.brandAvailability).isEqualTo(availability)
    }

    private fun assertAvailabilityForProductWithVariations(
        product: Product,
        productAvailability: Product.BrandAvailability,
        variationNameToAvailability: Map<String, Product.BrandAvailability>,
    ) {
        assertThat(product.brandAvailability).isEqualTo(productAvailability)
        variationNameToAvailability.entries.map { (variationName, availability) ->
            assertThat(product.getOptionByName(variationName).brandAvailability).isEqualTo(availability)
        }
    }

    private val ProductOption.availableQuantity: InventoryQuantity
        get() = transactor.callPrimaryReadOnly { session ->
            val optionToken = token!!.toToken<PRODUCT_OPTION>()
            inventoryQuantityReader.getQuantitiesInSession(session, setOf(optionToken)).getValue(optionToken).onHand
        }

    private fun recomputeProductAvailability(
        productToken: Token<PRODUCT>,
        backorderedUntilDate: DateTime? = null,
    ) {
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)

            // compute product options first as it's required for product availability
            for (dbOption in dbProduct.getNonDeletedOptions()) {
                productBrandAvailabilityManager.recomputeProductOptionAvailability(
                    session = session,
                    dbProduct = dbProduct,
                    dbProductOption = dbOption,
                    backorderedUntilDate = backorderedUntilDate,
                )
            }

            productBrandAvailabilityManager.recomputeProductAvailability(session, dbProduct)
        }
    }
}
