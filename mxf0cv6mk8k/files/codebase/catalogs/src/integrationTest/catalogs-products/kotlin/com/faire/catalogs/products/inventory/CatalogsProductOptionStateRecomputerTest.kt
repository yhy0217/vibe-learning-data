package com.faire.catalogs.products.inventory

import com.faire.api.isIllegalArgumentException
import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.createProduct
import com.faire.catalogs.products.getProduct
import com.faire.catalogs.products.inventory.service.ProductOptionStateRecomputer
import com.faire.catalogs.taxonomy.fakeTaxonomyType
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.inventory.OrderInventoryTestUtils
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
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
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.State
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.scenario.TestScenarioRunner
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductOptionStateRecomputerTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productOptionStateRecomputer: ProductOptionStateRecomputer

    @Inject
    private lateinit var catalogsCRUDApiHelper: CatalogsCRUDApiHelper

    @Inject
    private lateinit var orderInventoryTestUtils: OrderInventoryTestUtils

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var taxonomyTypeTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var brand: BrandEvent
    private lateinit var brandUserTester: BrandUserTester

    private lateinit var otherProductOption: ProductOption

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
        otherProductOption = testScenario.product.options.single()

        taxonomyTypeTestUtils.createTaxonomiesForTest()

        val product = setupProduct()

        createdProduct = catalogsCRUDApiHelper.createProduct(product, ProductCreationSource.adminBulkUpload)
        with(createdProduct) {
            assertThat(state).isEqualTo(State.FOR_SALE)
            assertThat(options.map { it.state })
                .allMatch { it == State.FOR_SALE }
        }

        smallOptionToken = createdProduct.getOptionByName("S").token!!.toToken()
        mediumOptionToken = createdProduct.getOptionByName("M").token!!.toToken()
        largeOptionToken = createdProduct.getOptionByName("L").token!!.toToken()

        createdProductToken = createdProduct.token!!.toToken()
    }

    @Test
    fun `recomputing multiple options recomputes multiple sale states`() {
        // Backend owns inventory today, rather than catalogs. So it is synchronized via events.
        resetOnHand(
            smallOptionToken to InventoryQuantity.Quantity(-2L),
            mediumOptionToken to Quantity.Zero,
            largeOptionToken to InventoryQuantity.Quantity(6L),
        )

        productOptionStateRecomputer.recomputeStateForOptions(smallOptionToken, mediumOptionToken, largeOptionToken)

        with(brandUserTester.getProduct(createdProductToken)) {
            assertThat(state).isEqualTo(State.FOR_SALE)
            assertThat(getOptionByName("S").state)
                .isEqualTo(State.SALES_PAUSED)
            assertThat(getOptionByName("M").state)
                .isEqualTo(State.SALES_PAUSED)
            assertThat(getOptionByName("L").state)
                .isEqualTo(State.FOR_SALE)
        }

        resetOnHand(smallOptionToken to InventoryQuantity.Untracked)
        productOptionStateRecomputer.recomputeStateForOptions(smallOptionToken)

        with(brandUserTester.getProduct(createdProductToken)) {
            assertThat(state).isEqualTo(State.FOR_SALE)
            assertThat(getOptionByName("S").state)
                .isEqualTo(State.FOR_SALE) // UNTRACKED
            assertThat(getOptionByName("M").state)
                .isEqualTo(State.SALES_PAUSED) // 0 inventory
            assertThat(getOptionByName("L").state)
                .isEqualTo(State.FOR_SALE)
        }
    }

    @Test
    fun `if an option does not exist, does nothing`() {
        // we create a product option, with no product
        val optionToken = "po_nope".toToken<PRODUCT_OPTION>()

        productOptionStateRecomputer.recomputeStateForOptions(optionToken)
    }

    @Test
    fun `if an option does not belong to the passed product token, recompute fails`() {
        val notOwnedOptionToken = otherProductOption.token!!.toToken<PRODUCT_OPTION>()

        assertThatThrownBy {
            productOptionStateRecomputer.recomputeStateForOptions(smallOptionToken, notOwnedOptionToken)
        }.isIllegalArgumentException("All product options must belong to product: $createdProductToken")
    }

    private fun resetOnHand(
        vararg pairs: Pair<Token<PRODUCT_OPTION>, InventoryQuantity>,
    ) {
        for ((token, quantity) in pairs) {
            orderInventoryTestUtils.resetOnHandUnits(token, quantity)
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
                    lifecycleState = LifecycleState.PUBLISHED,
                    state = State.FOR_SALE,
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
            images = listOf(Image(url = "https://example.com")),
            lifecycleState = LifecycleState.PUBLISHED,
            state = State.FOR_SALE,
            taxonomyType = serviceEventFixture.fakeTaxonomyType(),
        )
        return product
    }

    private fun ProductOptionStateRecomputer.recomputeStateForOptions(
        vararg options: Token<PRODUCT_OPTION>,
    ) {
        recomputeStateForOptions(createdProductToken, options.toSet())
    }
}
