package com.faire.carts.actions

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.Clock
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetCartV2ActionPromoHighlighterTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()

        val today = clock.currentDateTime()
        testSetupHelper.createPromotionalEvent(
            insiderEarlyAccessStartAt = today.minusMonths(2),
            startAt = today.minusMonths(1),
            endAt = today.plusMonths(1),
        )
    }

    @Test
    fun `'BrandCartV2' and 'CartItemV2' protos have highlight fields populated`() {
        val promoBrand = testSetupHelper.createBrand()
        testSetupHelper.createMarketPromoCollection(
            promoBrand.token,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(100_00L, CurrencyUnit.USD),
                    discountBps = 5_00L,
                    freeShipping = true,
                ),
            ),
        )

        val promoProduct = testSetupHelper.publishProduct(brandToken = promoBrand.token)
        val promoProductOption = testSetupHelper.createProductOption(promoProduct.token)
        retailerUser.addToCart(promoProduct, promoProductOption, 11)

        val nonPromoBrand = testSetupHelper.createBrand()
        val nonPromoProduct = testSetupHelper.publishProduct(brandToken = nonPromoBrand.token)
        val nonPromoProductOption = testSetupHelper.createProductOption(nonPromoProduct.token)
        retailerUser.addToCart(nonPromoProduct, nonPromoProductOption, 11)

        val cart = retailerUser.getCart()

        val promoBrandCart = cart.brandCarts.first { it.brandToken == promoBrand.token.id }
        with(promoBrandCart) {
            assertThat(isBrandHighlightedForPromotionalEvent).isTrue()
            assertThat(cartItems.values).allMatch { it.isHighlightedProductFromPromotionalEvent == true }
        }

        val nonPromoBrandCart = cart.brandCarts.first { it.brandToken == nonPromoBrand.token.id }
        with(nonPromoBrandCart) {
            assertThat(isBrandHighlightedForPromotionalEvent).isFalse()
            assertThat(cartItems.values).allMatch { it.isHighlightedProductFromPromotionalEvent == false }
        }
    }
}
