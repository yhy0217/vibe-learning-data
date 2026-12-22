package com.faire.product_based_collections

import com.faire.api.isNotFound
import com.faire.brand.promos.createPromoCollection
import com.faire.carts.addToCartV2
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION_PROMO
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToCAD
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.money.FakeConversionRateRetriever
import com.faire.product.ProductBuilder
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.Product
import com.faire.proto.data.ProductBasedCollection
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.data.UpdateProductBasedCollectionItemRequest
import com.faire.scenario.TestScenarioRunner
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByFingerprint
import com.faire.test_scenario.PbcFreeDisplayPromoTestScenario
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.CORE_COLLECTIONS)
@ShareInjectorByFingerprint
internal class ProductBasedCollectionPromoProgressTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withProductBasedCollectionsIntegrationTestModules()
        .build()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var pbcFreeDisplayPromoTestScenario: PbcFreeDisplayPromoTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var conversionRateRetriever: FakeConversionRateRetriever

    private lateinit var brandUserTester: BrandUserTester
    private lateinit var retailerUserTester: RetailerUserTester
    private lateinit var productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>
    private lateinit var productBasedCollectionPromoToken: Token<PRODUCT_BASED_COLLECTION_PROMO>
    private lateinit var productBasedCollection: ProductBasedCollection
    private lateinit var freeDisplayProduct: Product

    private lateinit var collectionProduct1: Product
    private lateinit var collectionProduct2: Product

    @Before
    fun setUp() {
        val testScenario = testScenarioRunner.setup(pbcFreeDisplayPromoTestScenario)
        productBasedCollection = testScenario.productBasedCollection
        productBasedCollectionToken = productBasedCollection.token!!.toToken()
        val productBasedCollectionPromo = testScenario.productBasedCollection.productBasedCollectionPromos.first()
        productBasedCollectionPromoToken = productBasedCollectionPromo.token!!.toToken()
        brandUserTester = testScenario.brandUserTester
        retailerUserTester = testScenario.retailerUserTester
        freeDisplayProduct = testScenario.freeDisplayProduct
        collectionProduct1 = testScenario.collectionProduct1
        collectionProduct2 = testScenario.collectionProduct2

        // For readability, we use the hardcoded values throughout the test. Please update if the scenario changes.
        check(collectionProduct1.options.first().prices.single().wholesalePrice!! == moneyOf(20_00L, USD))
        check(collectionProduct2.options.first().prices.single().wholesalePrice!! == moneyOf(30_00L, USD))
        check(productBasedCollectionPromo.minimumOrderAmount!! == moneyOf(200_00L, USD))
    }

    @Test
    fun `retailer can fetch progress towards free display promo`() {
        // Add collectionProduct1 to cart
        retailerUserTester.addToCartV2(collectionProduct1, cases = 2L)

        with(getProgress()) {
            assertThat(this.currentOrderAmount).isEqualToUSD(40_00L) // $20 x 2
            assertThat(this.minimumOrderAmount).isEqualToUSD(200_00L)
        }

        // Add collectionProduct2 to cart
        retailerUserTester.addToCartV2(collectionProduct2, cases = 1L)

        with(getProgress()) {
            assertThat(this.currentOrderAmount).isEqualToUSD(70_00L) // $20 x 2 + $30 x 1
            assertThat(this.minimumOrderAmount).isEqualToUSD(200_00L)
        }
    }

    @Test
    fun `progress is only counted for products in the collection`() {
        // Add collectionProduct1 to cart
        retailerUserTester.addToCartV2(collectionProduct1, cases = 1L)

        with(getProgress()) {
            assertThat(this.currentOrderAmount).isEqualToUSD(20_00L) // $20 x 1
            assertThat(this.minimumOrderAmount).isEqualToUSD(200_00L)
        }

        // Add anotherBrandProduct to cart, which should not affect the calculation
        val anotherBrandProduct = productBuilderProvider.get()
            .setPricesByWholesale(100_00L)
            .build(brandUserTester.brandToken.toToken())

        retailerUserTester.addToCartV2(anotherBrandProduct, cases = 1L)

        with(getProgress()) {
            assertThat(this.currentOrderAmount).isEqualToUSD(20_00L) // $20 x 1
            assertThat(this.minimumOrderAmount).isEqualToUSD(200_00L)
        }
    }

    @Test
    fun `fetching progress for a promo only returns progress for the brand that has the promo`() {
        // Add collectionProduct1 to cart
        retailerUserTester.addToCartV2(collectionProduct1, cases = 3L)
        with(getProgress()) {
            assertThat(this.currentOrderAmount).isEqualToUSD(60_00L) // $20 x 3
            assertThat(this.minimumOrderAmount).isEqualToUSD(200_00L)
        }

        // Create another brand and add its product to the cart
        val anotherBrand = brandBuilderProvider.get().build()
        val anotherBrandProduct = productBuilderProvider.get()
            .setPricesByWholesale(100_00L)
            .build(anotherBrand.token!!.toToken())

        retailerUserTester.addToCartV2(anotherBrandProduct, cases = 1L)

        // Progress should only be for the brand that has the promo
        with(getProgress()) {
            assertThat(this.currentOrderAmount).isEqualToUSD(60_00L) // $20 x 3
            assertThat(this.minimumOrderAmount).isEqualToUSD(200_00L)
        }
    }

    @Test
    fun `products within the collection that have a product-specific-promotion attached use the post-discount value`() {
        // Add collectionProduct1 to cart
        retailerUserTester.addToCartV2(collectionProduct2, cases = 2L)
        with(getProgress()) {
            assertThat(this.currentOrderAmount).isEqualToUSD(60_00L) // $30 x 2
            assertThat(this.minimumOrderAmount).isEqualToUSD(200_00L)
        }

        brandUserTester.createPromoCollection(
            type = BrandPromoCollection.Type.PRODUCT,
            endAt = null,
            childPromos = listOf(
                BrandPromo(
                    discountBps = 20_00L,
                    productToken = collectionProduct2.token!!,
                ),
            ),
        )
        clock.advance(1, TimeUnit.DAYS)

        // collectionProduct2 is now 20% off
        with(getProgress()) {
            assertThat(this.currentOrderAmount).isEqualToUSD(48_00L) // ($30 * 0.8) x 2
            assertThat(this.minimumOrderAmount).isEqualToUSD(200_00L)
        }

        // The discount is not applied to collectionProduct1
        retailerUserTester.addToCartV2(collectionProduct1, cases = 1L)
        with(getProgress()) {
            assertThat(this.currentOrderAmount).isEqualToUSD(68_00L) // $20 x 1 + ($30 * 0.8) x 2
            assertThat(this.minimumOrderAmount).isEqualToUSD(200_00L)
        }
    }

    @Test
    fun `items removed from the collection are no longer counted`() {
        retailerUserTester.addToCartV2(collectionProduct1, collectionProduct2, cases = 1L)
        with(getProgress()) {
            assertThat(this.currentOrderAmount).isEqualToUSD(50_00L) // $20 x 1 + $30 x 1
            assertThat(this.minimumOrderAmount).isEqualToUSD(200_00L)
        }

        // Remove product 1 from the collection
        brandUserTester.updateBrandProductBasedCollectionItems(
            updateRequest = UpdateProductBasedCollectionItemRequest(
                deletedItems = productBasedCollection.items.filter {
                    it.product!!.productToken!! == collectionProduct1.token!!
                },
            ),
            productBasedCollectionToken = productBasedCollectionToken,
        )

        // Only product 2 is now counted
        with(getProgress()) {
            assertThat(this.currentOrderAmount).isEqualToUSD(30_00L) // $20 x 1
            assertThat(this.minimumOrderAmount).isEqualToUSD(200_00L)
        }
    }

    @Test
    fun `altering the minimum affects is reflected in the progress`() {
        val newMinimum = moneyOf(500_00L, USD)
        val pbcWithInactivePromo = productBasedCollection.copy(
            productBasedCollectionPromos = listOf(
                productBasedCollection.productBasedCollectionPromos.single().copy(minimumOrderAmount = newMinimum),
            ),
        )
        brandUserTester.updateProductBasedCollection(pbcWithInactivePromo)
        retailerUserTester.addToCartV2(collectionProduct1, cases = 1L)

        with(getProgress()) {
            assertThat(this.currentOrderAmount).isEqualToUSD(20_00L) // $20 x 1
            assertThat(this.minimumOrderAmount).isEqualToUSD(500_00L)
        }
    }

    @Test
    fun `fetching progress for an inactive promo returns 404`() {
        val pbcWithInactivePromo = productBasedCollection.copy(
            productBasedCollectionPromos = listOf(
                productBasedCollection.productBasedCollectionPromos.single().copy(isActive = false),
            ),
        )
        brandUserTester.updateProductBasedCollection(pbcWithInactivePromo)

        retailerUserTester.addToCartV2(collectionProduct1, cases = 1L)

        assertThatThrownBy { getProgress() }.isNotFound()
    }

    @Test
    fun `fetching progress with a promo from a different collection returns 404`() {
        // The promo belongs to `productBasedCollectionToken`; using any other collection token in the
        // path must be rejected even though the promo itself is valid.
        retailerUserTester.addToCartV2(collectionProduct1, cases = 1L)

        assertThatThrownBy {
            retailerUserTester.getProductBasedCollectionPromoProgressForRetailer(
                productBasedCollectionToken = Token.generate(),
                promoToken = productBasedCollectionPromoToken,
            )
        }.isNotFound()
    }

    @Test
    fun `fetching progress for a non-published collection's promo returns 404`() {
        // PUBLISHED → DRAFT is not allowed by the state machine, so ARCHIVED is the only non-PUBLISHED
        // transition we can test from the published seed state. Either way, only PUBLISHED collections
        // should be retailer-visible through this endpoint.
        val archivedCollection = productBasedCollection.copy(state = ProductBasedCollectionState.ARCHIVED)
        brandUserTester.updateProductBasedCollection(archivedCollection)

        retailerUserTester.addToCartV2(collectionProduct1, cases = 1L)

        assertThatThrownBy { getProgress() }.isNotFound()
    }

    @Test
    fun `retailer sees response in their own currency`() {
        conversionRateRetriever.configureRate(CurrencyUnit.USD, CurrencyUnit.CAD, 1.35)

        val canadianRetailer = retailerUserTesterFactory.signUp(country = "CAN")
        canadianRetailer.addToCartV2(collectionProduct1, cases = 2L)
        with(
            canadianRetailer.getProductBasedCollectionPromoProgressForRetailer(
                productBasedCollectionToken = productBasedCollectionToken,
                promoToken = productBasedCollectionPromoToken,
            ),
        ) {
            assertThat(this.currentOrderAmount).isEqualToCAD(54_00L) // $20 x 2 * 1.35
            assertThat(this.minimumOrderAmount).isEqualToCAD(270_00L) // $200 * 1.35
        }
    }

    private fun getProgress() = retailerUserTester.getProductBasedCollectionPromoProgressForRetailer(
        productBasedCollectionToken = productBasedCollectionToken,
        promoToken = productBasedCollectionPromoToken,
    )
}
