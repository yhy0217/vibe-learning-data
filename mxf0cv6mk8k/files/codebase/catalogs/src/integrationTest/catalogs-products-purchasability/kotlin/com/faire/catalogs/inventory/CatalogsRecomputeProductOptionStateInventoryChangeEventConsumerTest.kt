package com.faire.catalogs.inventory

import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.createProduct
import com.faire.catalogs.products.getProduct
import com.faire.catalogs.taxonomy.fakeTaxonomyType
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.inventory.OrderInventoryTestUtils
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.product.ProductCreationSource
import com.faire.product.adminBulkUpload
import com.faire.product.getOptionByName
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.scenario.TestScenarioRunner
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsRecomputeProductOptionStateInventoryChangeEventConsumerTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var catalogsCRUDApiHelper: CatalogsCRUDApiHelper

    @Inject
    private lateinit var taxonomyTypeTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var orderInventoryTestUtils: OrderInventoryTestUtils

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var tokenGenerator: StatefulFakeTokenGenerator

    private lateinit var brand: BrandEvent
    private lateinit var brandUserTester: BrandUserTester

    private lateinit var createdProduct: Product
    private lateinit var createdProductToken: Token<PRODUCT>
    private lateinit var smallOptionToken: Token<PRODUCT_OPTION>
    private lateinit var mediumOptionToken: Token<PRODUCT_OPTION>
    private lateinit var largeOptionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUserTester = testScenario.brandUser

        taxonomyTypeTestUtils.createTaxonomiesForTest()

        val product = setupProduct()

        createdProduct = catalogsCRUDApiHelper.createProduct(product, ProductCreationSource.adminBulkUpload)
        with(createdProduct) {
            assertThat(state).isEqualTo(Product.State.FOR_SALE)
            assertThat(options.map { it.state })
                .allMatch { it == Product.State.FOR_SALE }
        }

        smallOptionToken = createdProduct.getOptionByName("S").token!!.toToken()
        mediumOptionToken = createdProduct.getOptionByName("M").token!!.toToken()
        largeOptionToken = createdProduct.getOptionByName("L").token!!.toToken()

        createdProductToken = createdProduct.token!!.toToken()
    }

    @Test
    @RunJobs
    fun `adjusting inventory through on-hand events causes product option sale-states to update`() {
        // Backend owns inventory today, rather than catalogs. So it is synchronized via events.
        resetOnHand(
            smallOptionToken to InventoryQuantity.Quantity(-2L),
            mediumOptionToken to Quantity.Zero,
            largeOptionToken to InventoryQuantity.Quantity(6L),
        )

        with(brandUserTester.getProduct(createdProductToken.id)) {
            assertThat(state).isEqualTo(Product.State.FOR_SALE)
            assertThat(getOptionByName("S").state)
                .isEqualTo(Product.State.SALES_PAUSED)
            assertThat(getOptionByName("M").state)
                .isEqualTo(Product.State.SALES_PAUSED)
            assertThat(getOptionByName("L").state)
                .isEqualTo(Product.State.FOR_SALE)
        }

        resetOnHand(smallOptionToken to InventoryQuantity.Untracked)

        with(brandUserTester.getProduct(createdProductToken.id)) {
            assertThat(state).isEqualTo(Product.State.FOR_SALE)
            assertThat(getOptionByName("S").state)
                .isEqualTo(Product.State.FOR_SALE) // UNTRACKED
            assertThat(getOptionByName("M").state)
                .isEqualTo(Product.State.SALES_PAUSED) // 0 inventory
            assertThat(getOptionByName("L").state)
                .isEqualTo(Product.State.FOR_SALE)
        }
    }

    @Test
    @RunJobs
    fun `adjusting inventory through committed events causes product option sale-states to update`() {
        // Backend owns inventory today, rather than catalogs. So it is synchronized via events.
        resetCommitted(
            smallOptionToken to InventoryQuantity.Quantity(20L), // over sold
            mediumOptionToken to InventoryQuantity.Quantity(10L), // sold-out
            largeOptionToken to InventoryQuantity.Quantity(5L), // still available for sale
        )

        with(brandUserTester.getProduct(createdProductToken.id)) {
            assertThat(state).isEqualTo(Product.State.FOR_SALE)
            assertThat(getOptionByName("S").state)
                .isEqualTo(Product.State.SALES_PAUSED)
            assertThat(getOptionByName("M").state)
                .isEqualTo(Product.State.SALES_PAUSED)
            assertThat(getOptionByName("L").state)
                .isEqualTo(Product.State.FOR_SALE)
        }
    }

    private fun resetOnHand(
        vararg pairs: Pair<Token<PRODUCT_OPTION>, InventoryQuantity>,
    ) {
        for ((token, quantity) in pairs) {
            orderInventoryTestUtils.resetOnHandUnits(token, quantity)
        }
    }

    private fun resetCommitted(
        vararg pairs: Pair<Token<PRODUCT_OPTION>, InventoryQuantity.Quantity>,
    ) {
        for ((token, quantity) in pairs) {
            orderInventoryTestUtils.resetCommittedUnits(token, quantity.quantity)
        }
    }

    private fun setupProduct(): BrandProductUpdate {
        val optionSizes = listOf("S", "M", "L")

        val product = BrandProductUpdate(
            brandToken = brand.token.id,
            name = "name",
            variationMap = ProductVariationMap(
                listOf(
                    ProductVariationMap.Entry("size", optionSizes),
                ),
            ),
            options = (0..2).map { idx ->
                BrandProductOptionUpdate(
                    lifecycleState = Product.LifecycleState.PUBLISHED,
                    state = Product.State.FOR_SALE,
                    availableUnits = 10L,
                    variations = listOf(ProductVariation("size", optionSizes[idx])),
                    prices = listOf(
                        ProductOption.Price(
                            wholesalePrice = moneyOf(10_00L, USD),
                            retailPrice = moneyOf(20_00L, USD),
                            geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                        ),
                    ),
                )
            },
            unitMultiplier = 1L,
            // token is required to disambiguate the image if tests are run in parallel
            images = listOf(
                Image(
                    token = tokenGenerator.generateToken<IMAGE>(TokenType.IMAGE).id,
                    url = "https://example.com",
                ),
            ),
            lifecycleState = Product.LifecycleState.PUBLISHED,
            state = Product.State.FOR_SALE,
            taxonomyType = serviceEventFixture.fakeTaxonomyType(),
        )
        return product
    }
}
