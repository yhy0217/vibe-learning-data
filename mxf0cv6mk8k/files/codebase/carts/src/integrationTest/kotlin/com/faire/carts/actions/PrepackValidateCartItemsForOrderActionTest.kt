package com.faire.carts.actions

import com.faire.carts.PrePackTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItems
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Order
import com.faire.proto.data.ProductCollection
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class PrepackValidateCartItemsForOrderActionTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var prePackTestUtils: PrePackTestUtils

    @Test
    fun `prepack cart items for order - order succeeds`() {
        val brand = testSetupHelper.createBrand()
        val (_, _, prepack) = prePackTestUtils.makeProductWithVariationsAndCreatePrePack(brand.token)

        val retailerUser = retailerUserTesterFactory.create()
        retailerUser.addPrePackToCart(prepack.token)

        val cart = retailerUser.getLeanCart().cart!!

        val validateOrderResponse = retailerUser.validateCartItemsForOrder(
            retailerUser.cartToken.id,
            cart.items.map { it.token!! },
        )

        assertThat(validateOrderResponse.failureReason).isNull()
    }

    @Test
    fun `prepacks priced in different currencies for the same retailer - order succeeds`() {
        // Regression test for FD-357168: PrePackCartRuleChecker.checkStalePrice used to compare each
        // pack's price against an arbitrary entry from the whole cart's price map, so a USD prepack
        // was flagged stale whenever a differently-priced (e.g. EUR) prepack from another brand
        // happened to come first.
        val usdBrand = testSetupHelper.createBrand()
        val (_, _, usdPrepack) = prePackTestUtils.makeProductWithVariationsAndCreatePrePack(usdBrand.token)

        val eurBrand = testSetupHelper.createBrand()
        val eurPrepack = prePackTestUtils.makePrepackWithGeoSpecificPricing(eurBrand.token)

        val retailerUser = retailerUserTesterFactory.create()
        retailerUser.addPrePackToCart(usdPrepack.token)
        retailerUser.addPrePackToCart(eurPrepack.token)

        val cart = retailerUser.getLeanCart().cart!!

        val validateOrderResponse = retailerUser.validateCartItemsForOrder(
            retailerUser.cartToken.id,
            cart.items.map { it.token!! },
        )

        assertThat(validateOrderResponse.failureReason).isNull()
    }

    @Test
    fun `product collections is draft - order fails`() {
        val brand = testSetupHelper.createBrand()
        val (_, _, prepack) = prePackTestUtils.makeProductWithVariationsAndCreatePrePack(brand.token)

        val retailerUser = retailerUserTesterFactory.create()
        val cartItems = retailerUser.addPrePackToCart(prepack.token).getAllCartItems()
        testSetupHelper.updateProductCollection(prepack.token) { event ->
            event.copy(state = ProductCollection.State.DRAFT)
        }

        val validateOrderResponse = retailerUser.validateCartItemsForOrder(
            retailerUser.cartToken.id,
            cartItems.map { it.token!! },
        )

        assertThat(validateOrderResponse.failureReason!!).isEqualTo(Order.FailureReason.CART_CONTAINS_STALE_ITEMS)
        assertThat(validateOrderResponse.failedBrandTokens.single()).isEqualTo(brand.token.id)
    }

    @Test
    fun `removing option from prepack - order fails`() {
        val brand = testSetupHelper.createBrand()
        val (_, productOptions, prepack) = prePackTestUtils.makeProductWithVariationsAndCreatePrePack(brand.token)

        val retailerUser = retailerUserTesterFactory.create()
        val cartItems = retailerUser.addPrePackToCart(prepack.token).getAllCartItems()

        testSetupHelper.updateProductCollection(prepack.token) { event ->
            event.copy(
                prepackItems = prepack.prepackItems.filter { item ->
                    item.productOptionToken != productOptions[0].token
                },
            )
        }

        val validateOrderResponse = retailerUser.validateCartItemsForOrder(
            retailerUser.cartToken.id,
            cartItems.map { it.token!! },
        )

        assertThat(validateOrderResponse.failureReason!!).isEqualTo(Order.FailureReason.CART_CONTAINS_STALE_ITEMS)
        assertThat(validateOrderResponse.failedBrandTokens.single()).isEqualTo(brand.token.id)
    }

    @Test
    fun `adding option to prepack - order fails`() {
        val brand = testSetupHelper.createBrand()
        val (product, _, prepack) = prePackTestUtils.makeProductWithVariationsAndCreatePrePack(brand.token)

        val retailerUser = retailerUserTesterFactory.create()
        val cartItems = retailerUser.addPrePackToCart(prepack.token).getAllCartItems()

        val newProductOption = testSetupHelper.createProductOption(productToken = product.token)
        testSetupHelper.updateProductCollection(prepack.token) { event ->
            event.copy(
                prepackItems = event.prepackItems + ProductCollectionEvent.Item(
                    token = Token.generate(),
                    productOptionToken = newProductOption.token,
                    productToken = product.token,
                    quantity = 1L,
                ),
            )
        }

        val validateOrderResponse = retailerUser.validateCartItemsForOrder(
            retailerUser.cartToken.id,
            cartItems.map { it.token!! },
        )

        assertThat(validateOrderResponse.failureReason!!).isEqualTo(Order.FailureReason.CART_CONTAINS_STALE_ITEMS)
        assertThat(validateOrderResponse.failedBrandTokens.single()).isEqualTo(brand.token.id)
    }

    @Test
    fun `changing ratio of prepack - order fails`() {
        val brand = testSetupHelper.createBrand()
        val (_, _, prepack) = prePackTestUtils.makeProductWithVariationsAndCreatePrePack(brand.token)

        val retailerUser = retailerUserTesterFactory.create()
        val cartItems = retailerUser.addPrePackToCart(prepack.token).getAllCartItems()

        testSetupHelper.updateProductCollection(prepack.token) { event ->
            event.copy(prepackItems = event.prepackItems.map { item -> item.copy(quantity = 2) })
        }

        val validateOrderResponse = retailerUser.validateCartItemsForOrder(
            retailerUser.cartToken.id,
            cartItems.map { it.token!! },
        )

        assertThat(validateOrderResponse.failureReason!!).isEqualTo(Order.FailureReason.CART_CONTAINS_STALE_ITEMS)
        assertThat(validateOrderResponse.failedBrandTokens.single()).isEqualTo(brand.token.id)
    }
}
