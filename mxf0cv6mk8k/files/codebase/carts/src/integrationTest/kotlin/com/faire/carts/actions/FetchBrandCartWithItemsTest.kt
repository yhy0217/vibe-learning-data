package com.faire.carts.actions

import com.faire.address.Country
import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.issues.auto_resolution.AutoResolutionTask
import com.faire.carts.issues.auto_resolution.TestAutoResolutionTaskConfigWriter
import com.faire.carts.proto.FetchBrandCartWithItemsRequest
import com.faire.carts.proto.FetchBrandCartWithItemsResponse
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToGBP
import com.faire.core.protos.productToken
import com.faire.money.FakeConversionRateRetriever
import com.faire.proto.carts.BatchUpdateCartItemSelectedRequest
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.carts.UpdateCartRequestV2.CartItemForUpdate
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class FetchBrandCartWithItemsTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var fetchBrandCartWithItemsAction: FetchBrandCartWithItemsAction

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var autoResolutionTaskConfigWriter: TestAutoResolutionTaskConfigWriter

    @Inject
    private lateinit var conversionRateRetriever: FakeConversionRateRetriever

    private lateinit var retailerUserTester: RetailerUserTester
    private lateinit var retailerUserTester2: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var brand2: BrandEvent
    private lateinit var product: TestSetupProduct
    private lateinit var product2: TestSetupProduct

    @BeforeEach
    fun setup() {
        retailerUserTester = retailerUserTesterFactory.create()
        retailerUserTester2 = retailerUserTesterFactory.create()

        brand = testSetupHelper.createBrand()
        brand2 = testSetupHelper.createBrand()

        product = productBuilderProvider.get().build(brand)
        product2 = productBuilderProvider.get().build(brand2)
    }

    @Test
    fun `fetch brand carts with items`() {
        retailerUserTester.addToCart(product, product2)
        retailerUserTester2.addToCart(product)

        with(
            fetchBrandCartWithItemsAction.FetchBrandCartWithItems(
                FetchBrandCartWithItemsRequest(token = retailerUserTester.cartToken.id),
            ),
        ) {
            assertThat(brandCarts.map { it.brandCart!!.brandToken })
                .containsExactlyInAnyOrder(brand.token.id, brand2.token.id)
            assertThat(brandCarts.flatMap { it.items.map { item -> item.productToken } })
                .containsExactlyInAnyOrder(product.token, product2.token)
        }

        with(
            fetchBrandCartWithItemsAction.FetchBrandCartWithItems(
                FetchBrandCartWithItemsRequest(token = retailerUserTester2.cartToken.id),
            ),
        ) {
            assertThat(brandCarts.map { it.brandCart!!.brandToken }).containsExactly(brand.token.id)
            assertThat(brandCarts.flatMap { it.items.map { item -> item.productToken } })
                .containsExactly(product.token)
        }
    }

    @Test
    fun `selected brand carts are returned`() {
        retailerUserTester.addToCart(product, product2)
        retailerUserTester2.addToCart(product)

        with(
            fetchBrandCartWithItemsAction.FetchBrandCartWithItems(
                FetchBrandCartWithItemsRequest(
                    token = retailerUserTester.cartToken.id,
                    brandTokens = listOf(brand.token.id, brand2.token.id),
                ),
            ),
        ) {
            assertThat(brandCarts.map { it.brandCart!!.brandToken })
                .containsExactlyInAnyOrder(brand.token.id, brand2.token.id)
            assertThat(brandCarts.flatMap { it.items.map { item -> item.productToken } })
                .containsExactlyInAnyOrder(product.token, product2.token)
        }

        with(
            fetchBrandCartWithItemsAction.FetchBrandCartWithItems(
                FetchBrandCartWithItemsRequest(
                    token = retailerUserTester.cartToken.id,
                    brandTokens = listOf(brand2.token.id),
                ),
            ),
        ) {
            assertThat(brandCarts.map { it.brandCart!!.brandToken }).containsExactly(brand2.token.id)
            assertThat(brandCarts.flatMap { it.items.map { item -> item.productToken } })
                .containsExactly(product2.token)
        }

        with(
            fetchBrandCartWithItemsAction.FetchBrandCartWithItems(
                FetchBrandCartWithItemsRequest(
                    token = retailerUserTester2.cartToken.id,
                    brandTokens = listOf(brand.token.id),
                ),
            ),
        ) {
            assertThat(brandCarts.map { it.brandCart!!.brandToken }).containsExactly(brand.token.id)
            assertThat(brandCarts.flatMap { it.items.map { item -> item.productToken } })
                .containsExactly(product.token)
        }

        assertThat(
            fetchBrandCartWithItemsAction.FetchBrandCartWithItems(
                FetchBrandCartWithItemsRequest(
                    token = retailerUserTester2.cartToken.id,
                    brandTokens = listOf(brand2.token.id),
                ),
            ).brandCarts,
        ).isEmpty()
    }

    @Test
    fun `empty brand carts are not returned`() {
        // products from brands 1 and 2 are added to the cart
        val updateCartResponse = retailerUserTester.addToCart(product, product2)
        val cartItemToken = updateCartResponse.brandCarts.single { it.brandToken == brand.token.id }.cartItems.keys.single()

        // remove the product from brand 1
        retailerUserTester.removeFromCart(cartItemToken.toToken())

        val response = fetchBrandCartWithItemsAction.FetchBrandCartWithItems(
            FetchBrandCartWithItemsRequest(token = retailerUserTester.cartToken.id),
        )
        with(response) {
            assertThat(brandCarts.map { it.brandCart!!.brandToken }).containsExactly(brand2.token.id)
            assertThat(brandCarts.flatMap { it.items.map { item -> item.productToken } })
                .containsExactly(product2.token)
        }
    }

    @Test
    fun `cart items carry their selected state`() {
        val updateCartResponse = retailerUserTester.addToCart(product, product2)
        val unselectedCartItemToken = updateCartResponse.brandCarts
            .single { it.brandToken == brand2.token.id }
            .cartItems.keys.single()

        retailerUserTester.batchUpdateCartItemsSelected(
            BatchUpdateCartItemSelectedRequest(
                selectedByCartItemToken = mapOf(unselectedCartItemToken to false),
            ),
        )

        val response = fetchBrandCartWithItemsAction.FetchBrandCartWithItems(
            FetchBrandCartWithItemsRequest(token = retailerUserTester.cartToken.id),
        )

        assertThat(response.brandCarts.flatMap { it.items }.associate { it.productToken to it.cartItem!!.selected })
            .containsExactlyInAnyOrderEntriesOf(mapOf(product.token to true, product2.token to false))
    }

    @Test
    fun `saved for later filter brand carts with items`() {
        retailerUserTester.addToCart(product, product2)

        retailerUserTester.updateCart(
            UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand2.token.id,
                        savedForLater = true,
                    ),
                ),
            ),
        )

        with(
            fetchBrandCartWithItemsAction.FetchBrandCartWithItems(
                FetchBrandCartWithItemsRequest(token = retailerUserTester.cartToken.id),
            ),
        ) {
            assertThat(brandCarts.map { it.brandCart!!.brandToken })
                .containsExactlyInAnyOrder(brand.token.id, brand2.token.id)
            assertThat(brandCarts.flatMap { it.items.map { item -> item.productToken } })
                .containsExactlyInAnyOrder(product.token, product2.token)
        }

        with(
            fetchBrandCartWithItemsAction.FetchBrandCartWithItems(
                FetchBrandCartWithItemsRequest(token = retailerUserTester.cartToken.id, state = BrandCart.State.ACTIVE),
            ),
        ) {
            assertThat(brandCarts.single().brandCart!!.brandToken)
                .isEqualTo(brand.token.id)
            assertThat(brandCarts.single().items.single().productToken)
                .isEqualTo(product.token)
        }

        with(
            fetchBrandCartWithItemsAction.FetchBrandCartWithItems(
                FetchBrandCartWithItemsRequest(token = retailerUserTester.cartToken.id, state = BrandCart.State.SAVED_FOR_LATER),
            ),
        ) {
            assertThat(brandCarts.single().brandCart!!.brandToken)
                .isEqualTo(brand2.token.id)
            assertThat(brandCarts.single().items.single().productToken)
                .isEqualTo(product2.token)
        }
    }

    @Test
    fun `do not return checked out brand carts when no state is passed`() {
        retailerUserTester.addToCart(product, product2)

        // checkout both brands in cart
        retailerUserTester.checkoutCart(listOf(brand.token, brand2.token))

        val response = fetchBrandCartWithItemsAction.FetchBrandCartWithItems(
            FetchBrandCartWithItemsRequest(token = retailerUserTester.cartToken.id),
        )

        assertThat(response.brandCarts).isEmpty()
    }

    @Test
    @RunJobs
    fun `can get auto removed brand carts when requested`() {
        autoResolutionTaskConfigWriter.createSyncConfig()

        retailerUserTester.addToCart(product)

        testSetupHelper.updateProduct(product.token) { it.copy(state = SALES_PAUSED, lifecycleState = UNPUBLISHED) }

        taskRunner.runTask<AutoResolutionTask>()

        val responseWithAutoRemoved = fetchBrandCartWithItemsAction.FetchBrandCartWithItems(
            FetchBrandCartWithItemsRequest(
                token = retailerUserTester.cartToken.id,
                includeAutoRemovedBrandCarts = true,
            ),
        )
        with(responseWithAutoRemoved.brandCarts.single()) {
            assertThat(items).isEmpty()
            assertThat(brandCart!!.brandToken).isEqualTo(brand.token.id)
        }

        val responseWithoutAutoRemoved = fetchBrandCartWithItemsAction.FetchBrandCartWithItems(
            FetchBrandCartWithItemsRequest(token = retailerUserTester.cartToken.id),
        )
        assertThat(responseWithoutAutoRemoved.brandCarts).isEmpty()
    }

    @Test
    @RunJobs
    @Suppress("ThreadSleepShouldBeReplacedWithClock")
    fun `tester price uses retailer currency when different from brand currency`() {
        conversionRateRetriever.configureRate(GBP, USD, 2.0)

        val ukRetailerUserTester = retailerUserTesterFactory.create(country = Country.GBR, currency = GBP)

        val usBrand = testSetupHelper.createBrand()
        val productWithTester = productBuilderProvider.get()
            .setTesterPriceCents(5_00L) // $5.00 USD
            .build(usBrand)

        ukRetailerUserTester.addToCart(productWithTester)

        Thread.sleep(5_000)

        val response = fetchBrandCartWithItemsAction.FetchBrandCartWithItems(
            FetchBrandCartWithItemsRequest(token = ukRetailerUserTester.cartToken.id),
        )

        with(response.brandCarts.single().items.single().cartItem!!) {
            assertThat(includesTester).isTrue()
            assertThat(testerPrice).isEqualToGBP(2_50L)
        }
    }

    @Test
    fun `item-level saved-for-later items are excluded`() {
        retailerUserTester.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(
                        productOptionToken = product.options.first().token.id,
                        quantity = 1L,
                    ),
                    CartItemForUpdate(
                        productOptionToken = product2.options.first().token.id,
                        quantity = 1L,
                        savedForLater = true,
                    ),
                ),
            ),
        )

        val response = retailerUserTester.fetchBrandCartWithItemsInSession()

        assertThat(response.brandCarts).hasSize(2)
        assertThat(response.brandCarts.flatMap { it.items.map { item -> item.productToken } })
            .containsExactly(product.token)
        val savedBrandCart = response.brandCarts.single { it.brandCart!!.brandToken == brand2.token.id }
        assertThat(savedBrandCart.items).isEmpty()
    }

    private fun RetailerUserTester.fetchBrandCartWithItemsInSession(): FetchBrandCartWithItemsResponse {
        return inSession {
            fetchBrandCartWithItemsAction.FetchBrandCartWithItems(
                FetchBrandCartWithItemsRequest(token = cartToken.id),
            )
        }
    }
}
