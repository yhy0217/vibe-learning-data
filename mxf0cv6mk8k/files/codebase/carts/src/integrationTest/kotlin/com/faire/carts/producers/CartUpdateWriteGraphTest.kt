package com.faire.carts.producers

import com.faire.api.isTooManyRequests
import com.faire.carts.CartSetting.CART_UPDATE_COALESCING_LOCK_GIVE_UP_TIME
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.UpdateCartResultAndLoggingData
import com.faire.carts.getSingleCartItem
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.cluster.lock.RefreshableGlobalLock
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.carts.UpdateCartRequestV2.CartItemForUpdate
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.seconds

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartUpdateWriteGraphTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var graph: CartUpdateWriteGraph

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var refreshableGlobalLock: RefreshableGlobalLock

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `writes the update and returns the updated brand data`() {
        val brand = testSetupHelper.createBrand()
        val cartItemToken = retailerUser.addToCart(productBuilderProvider.get().build(brand))
            .getSingleCartItem().token!!.toToken<CART_ITEM>()

        val result = retailerUser.inSession { produceQuantityUpdate(cartItemToken.id, quantity = 3L) }

        assertThat(result.brandData.map { it.brandToken }).containsExactly(brand.token)
        assertThat(result.brandData.single().updatedCartItems).containsExactly(cartItemToken)
        assertThat(retailerUser.getCart().getSingleCartItem().quantity).isEqualTo(3)
    }

    @Test
    fun `returns too many requests when another update holds the coalescing lock`() {
        settingsMutator.writeSingleValue(CART_UPDATE_COALESCING_LOCK_GIVE_UP_TIME, 100L)
        val brand = testSetupHelper.createBrand()
        val cartItem = retailerUser.addToCart(productBuilderProvider.get().build(brand)).getSingleCartItem()
        val cartItemToken = cartItem.token!!.toToken<CART_ITEM>()

        refreshableGlobalLock.tryAcquire(
            lockName = "CartUpdateCoalescingLock:${retailerUser.cartToken}",
            lockDuration = 5.seconds,
        ) {
            assertThatThrownBy {
                retailerUser.inSession { produceQuantityUpdate(cartItemToken.id, quantity = 4L) }
            }.isTooManyRequests()
        }
        assertThat(retailerUser.getCart().getSingleCartItem().quantity).isEqualTo(cartItem.quantity)
    }

    private fun produceQuantityUpdate(cartItemToken: String, quantity: Long): UpdateCartResultAndLoggingData =
        graph.produces(
            request = CartUpdateRequest(
                cartToken = retailerUser.cartToken,
                cartItemsForUpdate = listOf(CartItemForUpdate(token = cartItemToken, quantity = quantity)),
                brandCartsForUpdate = listOf(),
                requestedShipDates = mapOf(),
                isForBrandInvoice = false,
            ),
            currencyUnit = CurrencyUnit.USD,
        )
}
