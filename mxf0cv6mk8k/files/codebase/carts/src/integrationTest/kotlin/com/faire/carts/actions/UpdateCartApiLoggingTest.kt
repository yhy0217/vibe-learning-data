package com.faire.carts.actions

import com.faire.TestInalyticsServiceClient
import com.faire.address.Country
import com.faire.address.GeoConstraints
import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getSingleCartItem
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToGBP
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.money.FakeConversionRateRetriever
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.data.ProductOption
import com.faire.proto.user_event_types.CartItemUpdateEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * More detailed test are covered in CartClientEventsLoggerTest. This test just ensures that the logging calls are made from these APIs.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class UpdateCartApiLoggingTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var inalyticsServiceClient: TestInalyticsServiceClient

    @Inject
    private lateinit var conversionRateRetriever: FakeConversionRateRetriever

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var testBrand: BrandEvent
    private lateinit var testProduct: ProductEvent
    private lateinit var testProductOption: ProductOptionEvent

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
        testBrand = testSetupHelper.createBrand()
        testProduct = testSetupHelper.publishProduct(brandToken = testBrand.token)
        testProductOption = testSetupHelper.createProductOption(productToken = testProduct.token)
    }

    @Test
    fun `addToCart logs cart changes`() {
        inalyticsServiceClient.clearCapturedEvents()

        val response = retailerUser.addToCart(testProduct, testProductOption, quantity = 2L)

        // Verify cart update succeeded and contains the expected items
        with(response) {
            assertThat(updatedBrandData).hasSize(1)
            assertThat(updatedBrandData.first().brandToken).isEqualTo(testBrand.token.id)
            assertThat(updatedBrandData.first().updatedCartItemTokens).hasSize(1)
        }

        // Verify that logging calls were made
        val capturedEvents = inalyticsServiceClient.getAllCapturedEventRequests()
        assertThat(capturedEvents).hasSize(1)

        val loggedEvent = capturedEvents.first().eventModel?.cartItemUpdateEvent
        assertThat(loggedEvent).isNotNull()
        with(loggedEvent!!) {
            assertThat(cartItemToken).isEqualTo(response.getSingleCartItem().token!!)
            assertThat(productToken).isEqualTo(testProduct.token.id)
            assertThat(productOptionToken).isEqualTo(testProductOption.token.id)
            assertThat(quantityInCart).isEqualTo(2L)
            assertThat(previousQuantityInCart).isEqualTo(0L)
            assertThat(savedForLater).isFalse()
            assertThat(previousSavedForLater).isFalse()
            assertThat(itemTotalUsd).isEqualToUSD(20_00L)
        }
    }

    @Test
    fun `addToCart logs total price converted to USD cents for non-USD items`() {
        conversionRateRetriever.configureRate(GBP, USD, 1.25)
        val ukRetailerUser = retailerUserTesterFactory.create(country = Country.GBR, currency = GBP)
        val gbpProductOption = testSetupHelper.createProductOption(
            productToken = testProduct.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = GeoConstraints.GBR_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(10_00L, GBP),
                    retailPrice = moneyOf(20_00L, GBP),
                ),
            ),
        )

        inalyticsServiceClient.clearCapturedEvents()

        val response = ukRetailerUser.addToCart(testProduct, gbpProductOption, quantity = 2L)
        assertThat(response.getSingleCartItem().price).isEqualToGBP(10_00L)

        with(getSingleLoggedCartItemUpdateEvent()) {
            assertThat(quantityInCart).isEqualTo(2L)
            assertThat(itemTotalUsd).isEqualToUSD(25_00L)
        }
    }

    @Test
    fun `removeFromCart logs cart changes`() {
        // First add item to cart
        retailerUser.addToCart(testProduct, testProductOption, quantity = 3L)
        val cartBefore = retailerUser.getCart()
        val testCartItemToken = cartBefore.getSingleCartItem().token!!.toToken<CART_ITEM>()

        // Then remove item from cart
        val response = retailerUser.removeFromCart(testCartItemToken)

        // Verify cart update succeeded
        assertThat(response.updatedBrandData).isEmpty() // Item was removed so the response has nothing

        // Verify that logging calls were made
        val capturedEvents = inalyticsServiceClient.getAllCapturedEventRequests()
        assertThat(capturedEvents).hasSize(2)

        // Events are not guaranteed to be in order
        assertThat(capturedEvents).allSatisfy { event ->
            val customEventData = event?.eventModel?.cartItemUpdateEvent
            assertThat(customEventData).isNotNull()
            // Both add and remove events should have the same cart item and product info
            with(customEventData!!) {
                assertThat(cartItemToken).isEqualTo(testCartItemToken.id)
                assertThat(productToken).isEqualTo(testProduct.token.id)
                assertThat(productOptionToken).isEqualTo(testProductOption.token.id)
            }
        }

        assertThat(capturedEvents.map { it.eventModel?.cartItemUpdateEvent?.quantityInCart }).containsExactlyInAnyOrder(3L, 0L)
        assertThat(capturedEvents.map { it.eventModel?.cartItemUpdateEvent?.itemTotalUsd?.let { total -> total.amountCents to total.currency } })
            .containsExactlyInAnyOrder(30_00L to "USD", 0L to "USD")
    }

    @Test
    fun `updateCart logs cart changes`() {
        // First add item to cart
        retailerUser.addToCart(testProduct, testProductOption, quantity = 2L)
        val cartBefore = retailerUser.getCart()
        val testCartItemToken = cartBefore.getSingleCartItem().token!!.toToken<CART_ITEM>()

        inalyticsServiceClient.clearCapturedEvents()

        // Then update item quantity
        val response = retailerUser.updateCart(testCartItemToken, quantity = 5L)

        // Verify cart update succeeded
        assertThat(response.updatedBrandData).hasSize(1)

        // Verify that logging calls were made
        val capturedEvents = inalyticsServiceClient.getAllCapturedEventRequests()
        assertThat(capturedEvents).hasSize(1)

        val loggedEvent = capturedEvents.first().eventModel?.cartItemUpdateEvent
        assertThat(loggedEvent).isNotNull()
        with(loggedEvent!!) {
            assertThat(cartItemToken).isEqualTo(testCartItemToken.id)
            assertThat(productToken).isEqualTo(testProduct.token.id)
            assertThat(productOptionToken).isEqualTo(testProductOption.token.id)
            assertThat(quantityInCart).isEqualTo(5L) // Updated quantity
            assertThat(previousQuantityInCart).isEqualTo(2L)
            assertThat(itemTotalUsd).isEqualToUSD(50_00L)
        }
    }

    @Test
    fun `updateCart logs saved for later when the item is saved for later`() {
        retailerUser.addToCart(testProduct, testProductOption, quantity = 2L)
        val testCartItemToken = retailerUser.getCart().getSingleCartItem().token!!.toToken<CART_ITEM>()

        inalyticsServiceClient.clearCapturedEvents()

        updateItemInBrandCart(testCartItemToken, quantity = 4L, savedForLater = true)

        with(getSingleLoggedCartItemUpdateEvent()) {
            assertThat(quantityInCart).isEqualTo(4L)
            assertThat(previousQuantityInCart).isEqualTo(2L)
            assertThat(savedForLater).isTrue()
            assertThat(previousSavedForLater).isFalse()
        }
    }

    @Test
    fun `updateCart does not log brand cart saved for later as item saved for later`() {
        retailerUser.addToCart(testProduct, testProductOption, quantity = 2L)
        val testCartItemToken = retailerUser.getCart().getSingleCartItem().token!!.toToken<CART_ITEM>()
        retailerUser.updateBrandCartSavedForLater(testBrand.token)

        inalyticsServiceClient.clearCapturedEvents()

        updateItemInBrandCart(testCartItemToken, quantity = 4L, savedForLater = null)

        with(getSingleLoggedCartItemUpdateEvent()) {
            assertThat(quantityInCart).isEqualTo(4L)
            assertThat(previousQuantityInCart).isEqualTo(2L)
            assertThat(savedForLater).isFalse()
            assertThat(previousSavedForLater).isFalse()
        }
    }

    private fun updateItemInBrandCart(cartItemToken: Token<CART_ITEM>, quantity: Long, savedForLater: Boolean?) {
        retailerUser.updateCart(
            UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = testBrand.token.id,
                        items = listOf(
                            UpdateCartRequestV2.CartItemForUpdate(
                                token = cartItemToken.id,
                                brandToken = testBrand.token.id,
                                quantity = quantity,
                                savedForLater = savedForLater,
                            ),
                        ),
                    ),
                ),
            ),
        )
    }

    private fun getSingleLoggedCartItemUpdateEvent(): CartItemUpdateEvent {
        val loggedEvent = inalyticsServiceClient.getAllCapturedEventRequests().single().eventModel?.cartItemUpdateEvent
        assertThat(loggedEvent).isNotNull()
        return loggedEvent!!
    }
}
