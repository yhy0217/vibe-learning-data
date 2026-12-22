package com.faire.carts.actions

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItems
import com.faire.carts.persistence.DbCartItemTable
import com.faire.carts.proto.ExcludeProductTokensInCartRequest
import com.faire.carts.proto.FetchCartItemsForBrandsRequest
import com.faire.carts.proto.GetCartItemsProductTokenInCartRequest
import com.faire.carts.proto.GetOldestCartItemCreatedAtRequest
import com.faire.carts.proto.UpdateCartItemQuantityRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.BrandBuilder
import com.faire.carts.test.ProductBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.CartItemWithoutProductFields
import com.faire.proto.data.Product
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.Duration
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit.HOURS

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class SimpleCartItemActionsTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var fetchCartItemsForBrandsAction: FetchCartItemsForBrandsAction

    @Inject
    private lateinit var getOldestCartItemCreatedAtAction: GetOldestCartItemCreatedAtAction

    @Inject
    private lateinit var getCartItemsProductTokenInCart: GetCartItemsProductTokenInCartAction

    @Inject
    private lateinit var excludeProductTokensInCartAction: ExcludeProductTokensInCartAction

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var updateCartItemQuantityAction: UpdateCartItemQuantityAction

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `get oldest item created at`() {
        val retailer1 = retailerUserTesterFactory.create()
        val retailer2 = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val product1 = productBuilderProvider.get().build(brand)
        val product2 = productBuilderProvider.get().build(brand)

        // Create item in a different cart
        retailer2.addToCart(product1)

        assertThat(
            getOldestCartItemCreatedAtAction.GetOldestCartItemCreatedAt(
                GetOldestCartItemCreatedAtRequest(token = retailer1.cartToken.id),
            ).createdAt,
        ).isNull()

        retailer1.addToCart(product1)

        clock.advance(5, HOURS)

        assertThat(
            getOldestCartItemCreatedAtAction.GetOldestCartItemCreatedAt(
                GetOldestCartItemCreatedAtRequest(token = retailer1.cartToken.id),
            ).createdAt,
        ).isEqualTo(clock.currentDateTime().minusHours(5).millis)

        clock.advance(5, HOURS)
        retailer1.addToCart(product2)

        assertThat(
            getOldestCartItemCreatedAtAction.GetOldestCartItemCreatedAt(
                GetOldestCartItemCreatedAtRequest(token = retailer1.cartToken.id),
            ).createdAt,
        ).isEqualTo(clock.currentDateTime().minusHours(10).millis)
    }

    @Test
    fun `get cart items product token in cart`() {
        val testStart = clock.currentDateTime()
        clock.advance(Duration.standardSeconds(1))
        val retailer = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val product1 = testSetupHelper.publishProduct(brandToken = brand.token)
        val p1option1 = testSetupHelper.createProductOption(productToken = product1.token)
        val p1option2 = testSetupHelper.createProductOption(productToken = product1.token)
        val product2 = testSetupHelper.publishProduct(brandToken = brand.token)
        val p2option1 = testSetupHelper.createProductOption(productToken = product2.token)
        val p2option2 = testSetupHelper.createProductOption(productToken = product2.token)

        retailer.addToCart(product = product1, productOption = p1option1)
        retailer.addToCart(product = product2, productOption = p2option2)

        val product1AddedAfter = clock.currentDateTime()
        clock.advance(Duration.standardSeconds(1))
        retailer.addToCart(product = product1, productOption = p1option2)
        clock.advance(Duration.standardSeconds(1))
        val product2AddedAfter = clock.currentDateTime()
        clock.advance(Duration.standardSeconds(1))
        retailer.addToCart(product = product2, productOption = p2option1)

        val response = getCartItemsProductTokenInCart.GetCartItemsProductTokenInCart(
            GetCartItemsProductTokenInCartRequest(
                token = retailer.cartToken.id,
                addedAfter = testStart.millis,
            ),
        )

        assertThat(response.cartItemProductTokens).satisfiesExactly(
            { cartItemProductToken ->
                assertThat(cartItemProductToken.productToken).isEqualTo(product2.token.id)
                assertThat(cartItemProductToken.addedToCartAt).isGreaterThan(product2AddedAfter.millis)
            },
            { cartItemProductToken ->
                assertThat(cartItemProductToken.productToken).isEqualTo(product1.token.id)
                assertThat(cartItemProductToken.addedToCartAt).isBetween(product1AddedAfter.millis, product2AddedAfter.millis)
            },
        )
    }

    @Test
    fun `get cart items product token in cart should not return if brand filter does not match`() {
        val testStart = clock.currentDateTime()
        clock.advance(Duration.standardSeconds(1))
        val retailer = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val brand2 = testSetupHelper.createBrand()
        val product1 = testSetupHelper.publishProduct(brandToken = brand.token)
        val p1option1 = testSetupHelper.createProductOption(productToken = product1.token)
        retailer.addToCart(product = product1, productOption = p1option1)

        val responseForRightBrand = getCartItemsProductTokenInCart.GetCartItemsProductTokenInCart(
            GetCartItemsProductTokenInCartRequest(
                token = retailer.cartToken.id,
                addedAfter = testStart.millis,
                brandToken = brand.token.id,
            ),
        )
        val responseForOtherBrand = getCartItemsProductTokenInCart.GetCartItemsProductTokenInCart(
            GetCartItemsProductTokenInCartRequest(
                token = retailer.cartToken.id,
                addedAfter = testStart.millis,
                brandToken = brand2.token.id,
            ),
        )

        assertThat(responseForOtherBrand.cartItemProductTokens).isEmpty()
        assertThat(responseForRightBrand.cartItemProductTokens).hasSize(1)
    }

    @Test
    fun `get cart items product token in cart should not return if added before filters`() {
        val retailer = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val product1 = testSetupHelper.publishProduct(brandToken = brand.token)
        val p1option1 = testSetupHelper.createProductOption(productToken = product1.token)
        retailer.addToCart(product = product1, productOption = p1option1)
        val product1AddedAt = clock.currentDateTime()
        clock.advance(Duration.standardSeconds(1))
        val product2 = testSetupHelper.publishProduct(brandToken = brand.token)
        val p2option1 = testSetupHelper.createProductOption(productToken = product2.token)
        retailer.addToCart(product = product2, productOption = p2option1)

        val response = getCartItemsProductTokenInCart.GetCartItemsProductTokenInCart(
            GetCartItemsProductTokenInCartRequest(
                token = retailer.cartToken.id,
                addedAfter = product1AddedAt.plus(Duration.millis(1)).millis, // should not return product 1
                brandToken = brand.token.id,
            ),
        )
        assertThat(response.cartItemProductTokens).satisfiesExactly(
            { cartItemProductToken ->
                assertThat(cartItemProductToken.productToken).isEqualTo(product2.token.id)
                assertThat(cartItemProductToken.addedToCartAt).isGreaterThan(product1AddedAt.millis)
            },
        )
    }

    @Test
    fun `get cart items product tokens should not return unavailable products or zero quantity items`() {
        val retailer = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val product1 = testSetupHelper.publishProduct(brandToken = brand.token)
        val p1option1 = testSetupHelper.createProductOption(productToken = product1.token)
        val product2 = testSetupHelper.publishProduct(brandToken = brand.token)
        val p2option1 = testSetupHelper.createProductOption(productToken = product2.token)

        retailer.addToCart(product = product1, productOption = p1option1)
        testSetupHelper.updateProduct(product1.token) {
            it.copy(lifecycleState = Product.LifecycleState.UNPUBLISHED)
        }
        retailer.addToCart(product = product2, productOption = p2option1, quantity = 0L)

        val response = getCartItemsProductTokenInCart.GetCartItemsProductTokenInCart(
            GetCartItemsProductTokenInCartRequest(
                token = retailer.cartToken.id,
                brandToken = brand.token.id,
            ),
        )
        assertThat(response.cartItemProductTokens).isEmpty()
    }

    @Test
    fun `exclude product tokens returns only tokens not in cart`() {
        val retailer = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val productInCart = testSetupHelper.publishProduct(brandToken = brand.token)
        val productInCartOption = testSetupHelper.createProductOption(productToken = productInCart.token)
        val productNotInCart = testSetupHelper.publishProduct(brandToken = brand.token)

        retailer.addToCart(product = productInCart, productOption = productInCartOption)

        val response = excludeProductTokensInCartAction.ExcludeProductTokensInCart(
            ExcludeProductTokensInCartRequest(
                cartToken = retailer.cartToken.id,
                productTokens = listOf(productInCart.token.id, productNotInCart.token.id),
            ),
        )

        assertThat(response.productTokens).containsExactly(productNotInCart.token.id)
    }

    @Test
    fun `exclude product tokens respects brand filter`() {
        val retailer = retailerUserTesterFactory.create()
        val brand1 = testSetupHelper.createBrand()
        val brand2 = testSetupHelper.createBrand()
        val brand1Product = testSetupHelper.publishProduct(brandToken = brand1.token)
        val brand1Option = testSetupHelper.createProductOption(productToken = brand1Product.token)
        val brand2Product = testSetupHelper.publishProduct(brandToken = brand2.token)
        val brand2Option = testSetupHelper.createProductOption(productToken = brand2Product.token)

        retailer.addToCart(product = brand1Product, productOption = brand1Option)
        retailer.addToCart(product = brand2Product, productOption = brand2Option)

        val response = excludeProductTokensInCartAction.ExcludeProductTokensInCart(
            ExcludeProductTokensInCartRequest(
                cartToken = retailer.cartToken.id,
                productTokens = listOf(brand1Product.token.id, brand2Product.token.id),
                brandToken = brand1.token.id,
            ),
        )

        assertThat(response.productTokens).containsExactly(brand2Product.token.id)
    }

    @Test
    fun `exclude product tokens returns empty when input is empty`() {
        val retailer = retailerUserTesterFactory.create()

        val response = excludeProductTokensInCartAction.ExcludeProductTokensInCart(
            ExcludeProductTokensInCartRequest(
                cartToken = retailer.cartToken.id,
                productTokens = listOf(),
            ),
        )

        assertThat(response.productTokens).isEmpty()
    }

    @Test
    fun `exclude product tokens ignores checked-out items`() {
        val retailer = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)

        retailer.addToCart(product = product, productOption = productOption)

        transactor.callPrimary { session ->
            val dbCartItem = session.createYawnCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.cartToken, retailer.cartToken)
                addEq(cartItems.productToken, product.token)
            }.uniqueResult()!!
            dbCartItem.checkedOutAt = clock.currentDateTime()
        }

        val response = excludeProductTokensInCartAction.ExcludeProductTokensInCart(
            ExcludeProductTokensInCartRequest(
                cartToken = retailer.cartToken.id,
                productTokens = listOf(product.token.id),
            ),
        )

        assertThat(response.productTokens).containsExactly(product.token.id)
    }

    @Test
    fun `exclude product tokens ignores zero-quantity items`() {
        val retailer = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)

        retailer.addToCart(product = product, productOption = productOption, quantity = 1L)
        retailer.addToCart(product = product, productOption = productOption, quantity = 0L)

        val response = excludeProductTokensInCartAction.ExcludeProductTokensInCart(
            ExcludeProductTokensInCartRequest(
                cartToken = retailer.cartToken.id,
                productTokens = listOf(product.token.id),
            ),
        )

        assertThat(response.productTokens).containsExactly(product.token.id)
    }

    @Test
    fun `update cart item quantity`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val product1 = productBuilderProvider.get().setUnitMultiplier(1L).build(brand)
        val product2 = productBuilderProvider.get().setUnitMultiplier(4L).build(brand)

        val response = retailerUser.addToCart(product1, product2)
        val cartItem1 = response.getAllCartItems().single { it.productToken == product1.token.id }
        val cartItem2 = response.getAllCartItems().single { it.productToken == product2.token.id }

        assertThat(cartItem1.quantity).isEqualTo(1)
        assertThat(cartItem2.quantity).isEqualTo(4)

        updateCartItemQuantityAction.UpdateCartItemQuantity(
            UpdateCartItemQuantityRequest(
                cartToken = retailerUser.cartToken.id,
                itemQuantities = mapOf(
                    cartItem1.token!! to 2L,
                    cartItem2.token!! to 8L,
                ),
            ),
        )

        with(retailerUser.getCart().getAllCartItems()) {
            assertThat(single { it.token == cartItem1.token }.quantity).isEqualTo(2)
            assertThat(single { it.token == cartItem2.token }.quantity).isEqualTo(8)
        }
    }

    @Test
    fun `fetch cart items for brands`() {
        val retailer = retailerUserTesterFactory.create()
        val brand1 = testSetupHelper.createBrand()
        val brand2 = testSetupHelper.createBrand()
        val product11 = productBuilderProvider.get().build(brand1)
        val product12 = productBuilderProvider.get().build(brand1)
        val product21 = productBuilderProvider.get().build(brand2)
        val product22 = productBuilderProvider.get().build(brand2)
        val product23 = productBuilderProvider.get().build(brand2)

        val response = retailer.addToCart(product11, product12, product21, product22, product23)

        val cartItem11 = response.getAllCartItems().single { it.productToken == product11.token.id }
        val cartItem12 = response.getAllCartItems().single { it.productToken == product12.token.id }
        val cartItem21 = response.getAllCartItems().single { it.productToken == product21.token.id }
        val cartItem22 = response.getAllCartItems().single { it.productToken == product22.token.id }
        val cartItem23 = response.getAllCartItems().single { it.productToken == product23.token.id }
        retailer.removeFromCart(cartItem23.token!!.toToken())

        val cartToken = retailer.cartToken
        assertThat(
            fetchNonDeletedCartItemsForBrand(retailer, cartToken).map { it.cartItem!!.token!! },
        ).containsExactlyInAnyOrder(cartItem11.token, cartItem12.token, cartItem21.token, cartItem22.token)

        assertThat(
            fetchCartItemsForBrandsAction.FetchCartItemsForBrands(
                FetchCartItemsForBrandsRequest(token = cartToken.id, includeDeleted = true),
            ).items.map { it.cartItem!!.token!! },
        ).containsExactlyInAnyOrder(
            cartItem11.token,
            cartItem12.token,
            cartItem21.token,
            cartItem22.token,
            cartItem23.token,
        )

        assertThat(
            fetchNonDeletedCartItemsForBrand(
                retailerUserTester = retailer,
                cartToken = cartToken,
                brandTokens = listOf(brand1.token, brand2.token),
            ).map { it.cartItem!!.token!! },
        ).containsExactlyInAnyOrder(cartItem11.token, cartItem12.token, cartItem21.token, cartItem22.token)

        assertThat(
            fetchNonDeletedCartItemsForBrand(
                retailerUserTester = retailer,
                cartToken = cartToken,
                brandTokens = listOf(brand1.token),
            ).map { it.cartItem!!.token!! },
        ).containsExactlyInAnyOrder(cartItem11.token, cartItem12.token)

        assertThat(
            fetchNonDeletedCartItemsForBrand(
                retailerUserTester = retailer,
                cartToken = cartToken,
                brandTokens = listOf(brand2.token),
            ).map { it.cartItem!!.token!! },
        ).containsExactlyInAnyOrder(cartItem21.token, cartItem22.token)
    }

    @Test
    fun `saved for later carts are returned in lean cart endpoint`() {
        val retailer = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val product1 = testSetupHelper.publishProduct(brandToken = brand.token)
        val p1option1 = testSetupHelper.createProductOption(productToken = product1.token)

        val brand2 = testSetupHelper.createBrand()
        val product21 = testSetupHelper.publishProduct(brandToken = brand2.token)
        val p21option21 = testSetupHelper.createProductOption(productToken = product21.token)

        retailer.addToCart(product = product1, productOption = p1option1)
        retailer.addToCart(product = product21, productOption = p21option21)
        retailer.updateBrandCartSavedForLater(brand2.token, savedForLater = true)

        assertThat(retailer.getLeanCart().cart!!.items).hasSize(2)
    }

    private fun fetchNonDeletedCartItemsForBrand(
        retailerUserTester: RetailerUserTester,
        cartToken: Token<CART>,
        brandTokens: List<Token<BRAND>> = listOf(),
    ): List<CartItemWithoutProductFields> {
        val itemsFromFetchCartItemsAction = fetchCartItemsForBrandsAction.FetchCartItemsForBrands(
            FetchCartItemsForBrandsRequest(token = cartToken.id, brandTokens = brandTokens.map { it.id }),
        ).items
        val itemsFromOrderDataAction = retailerUserTester.getOrderCartData(
            cartToken = cartToken,
            brandTokens = brandTokens,
        ).items

        assertThat(itemsFromFetchCartItemsAction).containsExactlyInAnyOrderElementsOf(itemsFromOrderDataAction)

        return itemsFromFetchCartItemsAction
    }
}
