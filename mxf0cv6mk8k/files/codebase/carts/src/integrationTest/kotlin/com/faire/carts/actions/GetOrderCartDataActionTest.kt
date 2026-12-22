package com.faire.carts.actions

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getSingleCartItem
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.retailers.toCartItemForUpdate
import com.faire.carts.singleAddedItemToken
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.carts.BatchUpdateCartItemSelectedRequest
import com.faire.proto.carts.CartItemV2
import com.faire.proto.carts.UpdateCartRequestV2
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetOrderCartDataActionTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    private lateinit var retailer: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: TestSetupProduct

    @BeforeEach
    fun setUp() {
        retailer = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        product = productBuilderProvider.get().build(brand)
    }

    @Test
    fun `LeanCart includes saved for later brands cart items`() {
        val savedForLaterBrand = testSetupHelper.createBrand()
        val savedForLaterProduct = productBuilderProvider.get().build(savedForLaterBrand)

        val cartItem1 = retailer.addToCart(product).getSingleCartItem()
        val cartItem2 = retailer.addToCart(savedForLaterProduct).getSingleCartItem()

        markBrandCartAsSavedForLater(cartItem1, savedForLaterBrand, cartItem2)

        with(retailer.getOrderCartData(retailer.cartToken)) {
            assertThat(this.cart!!.brandTokenToBrandCart).containsOnlyKeys(brand.token.id, savedForLaterBrand.token.id)
            assertThat(cart!!.items.map { it.token!! }).containsExactlyInAnyOrder(cartItem1.token, cartItem2.token)
            assertThat(items.map { it.cartItem!!.token!! }).containsExactlyInAnyOrder(cartItem1.token, cartItem2.token)
        }
    }

    @Test
    fun `GetOrderCartData excludes item-level saved-for-later items`() {
        val savedProduct = productBuilderProvider.get().build(brand)

        retailer.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = product.options.first().token.id,
                        quantity = 1L,
                    ),
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = savedProduct.options.first().token.id,
                        quantity = 1L,
                        savedForLater = true,
                    ),
                ),
            ),
        )

        with(retailer.getOrderCartData(retailer.cartToken)) {
            assertThat(cart!!.brandTokenToBrandCart).containsOnlyKeys(brand.token.id)
            assertThat(cart!!.items.map { it.productToken!! }).containsExactly(product.token.id)
            assertThat(items.map { it.cartItem!!.productToken!! }).containsExactly(product.token.id)
        }
    }

    @Test
    fun `unselected items are dropped only when includeOnlySelectedItems is requested`() {
        retailer.addToCart(product)
        val unselectedProduct = productBuilderProvider.get().build(brand)
        val unselectedCartItemToken = retailer.addToCart(unselectedProduct).singleAddedItemToken()

        unselect(unselectedCartItemToken)

        with(retailer.getOrderCartData(retailer.cartToken)) {
            assertThat(cart!!.brandTokenToBrandCart).containsOnlyKeys(brand.token.id)
            assertThat(cart!!.items.map { it.productToken!! })
                .containsExactlyInAnyOrder(product.token.id, unselectedProduct.token.id)
            assertThat(items.map { it.cartItem!!.productToken!! })
                .containsExactlyInAnyOrder(product.token.id, unselectedProduct.token.id)
        }

        with(retailer.getOrderCartData(retailer.cartToken, includeOnlySelectedItems = true)) {
            assertThat(cart!!.brandTokenToBrandCart).containsOnlyKeys(brand.token.id)
            assertThat(cart!!.items.map { it.productToken!! }).containsExactly(product.token.id)
            assertThat(items.map { it.cartItem!!.productToken!! }).containsExactly(product.token.id)
        }
    }

    @Test
    fun `a brand whose items are all unselected leaves the other brands able to be checked out`() {
        retailer.addToCart(product)
        val unselectedBrand = testSetupHelper.createBrand()
        val unselectedProduct1 = productBuilderProvider.get().build(unselectedBrand)
        val unselectedProduct2 = productBuilderProvider.get().build(unselectedBrand)
        val unselectedCartItemToken1 = retailer.addToCart(unselectedProduct1).singleAddedItemToken()
        val unselectedCartItemToken2 = retailer.addToCart(unselectedProduct2).singleAddedItemToken()

        unselect(unselectedCartItemToken1, unselectedCartItemToken2)

        with(retailer.getOrderCartData(retailer.cartToken)) {
            assertThat(cart!!.items.map { it.productToken!! }).containsExactlyInAnyOrder(
                product.token.id,
                unselectedProduct1.token.id,
                unselectedProduct2.token.id,
            )
            assertThat(items.map { it.cartItem!!.productToken!! }).containsExactlyInAnyOrder(
                product.token.id,
                unselectedProduct1.token.id,
                unselectedProduct2.token.id,
            )
            assertThat(cart!!.items.map { it.brandToken!! }).containsExactlyInAnyOrder(
                brand.token.id,
                unselectedBrand.token.id,
                unselectedBrand.token.id,
            )
            assertThat(cart!!.brandTokenToBrandCart).containsOnlyKeys(brand.token.id, unselectedBrand.token.id)
        }

        with(retailer.getOrderCartData(retailer.cartToken, includeOnlySelectedItems = true)) {
            assertThat(cart!!.items.map { it.productToken!! }).containsExactly(product.token.id)
            assertThat(items.map { it.cartItem!!.productToken!! }).containsExactly(product.token.id)
            assertThat(cart!!.items.map { it.brandToken!! }).containsExactly(brand.token.id)
            assertThat(cart!!.brandTokenToBrandCart).containsOnlyKeys(brand.token.id, unselectedBrand.token.id)
        }
    }

    private fun unselect(vararg cartItemTokens: Token<CART_ITEM>) {
        retailer.batchUpdateCartItemsSelected(
            BatchUpdateCartItemSelectedRequest(
                selectedByCartItemToken = cartItemTokens.associate { it.id to false },
            ),
        )
    }

    private fun markBrandCartAsSavedForLater(
        activeBrandCartItem: CartItemV2,
        savedForLaterBrand: BrandEvent,
        savedForlaterBrandCartItem: CartItemV2,
    ) {
        retailer.updateCart(
            UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand.token.id,
                        items = listOf(activeBrandCartItem.toCartItemForUpdate()),
                        savedForLater = false,
                    ),
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = savedForLaterBrand.token.id,
                        items = listOf(savedForlaterBrandCartItem.toCartItemForUpdate()),
                        savedForLater = true,
                    ),
                ),
            ),
        )
    }
}
