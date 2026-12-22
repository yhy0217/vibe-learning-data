package com.faire.carts.actions

import com.faire.api.isTooManyRequests
import com.faire.brands.BrandEvent
import com.faire.carts.CartSetting.CART_UPDATE_COALESCING_LOCK_GIVE_UP_TIME
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItems
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.cluster.lock.RefreshableGlobalLock
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.seconds

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class UpdateCartCoalescingLockIntegrationTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var refreshableGlobalLock: RefreshableGlobalLock

    private lateinit var retailer: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent
    private lateinit var productOption: ProductOptionEvent

    @BeforeEach
    fun setUp() {
        retailer = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        product = testSetupHelper.publishProduct(brandToken = brand.token)
        productOption = testSetupHelper.createProductOption(productToken = product.token)
    }

    @Test
    fun `update cart succeeds under the coalescing lock`() {
        val addResponse = retailer.addToCart(product, productOption)
        val cartItemToken = addResponse.getAllCartItems().single().token!!.toToken<CART_ITEM>()

        val updateResponse = retailer.updateCart(cartItemToken = cartItemToken, quantity = 3)

        assertThat(updateResponse.getAllCartItems().single().quantity).isEqualTo(3)
    }

    @Test
    fun `update cart returns too many requests when coalescing lock is held`() {
        settingsMutator.writeSingleValue(CART_UPDATE_COALESCING_LOCK_GIVE_UP_TIME, 100L)

        val addResponse = retailer.addToCart(product, productOption)
        val cartItemToken = addResponse.getAllCartItems().single().token!!.toToken<CART_ITEM>()
        val lockName = "CartUpdateCoalescingLock:${retailer.cartToken}"

        refreshableGlobalLock.tryAcquire(
            lockName = lockName,
            lockDuration = 5.seconds,
        ) {
            assertThatThrownBy {
                retailer.updateCart(cartItemToken = cartItemToken, quantity = 4)
            }.isTooManyRequests()
        }
    }
}
