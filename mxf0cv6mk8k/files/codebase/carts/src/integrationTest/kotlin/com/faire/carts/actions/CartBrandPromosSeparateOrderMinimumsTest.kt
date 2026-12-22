package com.faire.carts.actions

import com.faire.carts.CoreCartSetting.ENABLE_ON_SALE_CART_PRIORITIZATION_261202
import com.faire.carts.CoreCartSetting.ENABLE_SEPARATE_ORDER_MINIMUMS_RETAILER_261027
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.BrandBuilder
import com.faire.carts.test.ProductBuilder
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping.PER_SHIP_DATE
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartBrandPromosSeparateOrderMinimumsTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Test
    fun `all shipments under minimum show static promo copy and apply no brand promo`() {
        val retailerUser = createPerShipmentMinimumCartWithPromo(
            inStockWholesalePriceCents = 100_00L,
            preorderWholesalePriceCents = 80_00L,
        )

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isEqualTo("Up to 20% off")
            assertThat(brandPromos).isNullOrEmpty()
        }
    }

    @Test
    fun `some shipments above minimum use above-minimum total for Add amount`() {
        // Above-minimum total is the $250 in-stock shipment. Next tier is 20% at $350, so
        // "Add $100 for 20% off". Full cart is $350, which would already clear that tier.
        val retailerUser = createPerShipmentMinimumCartWithPromo(
            inStockWholesalePriceCents = 250_00L,
            preorderWholesalePriceCents = 100_00L,
        )

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isEqualTo("Add $100 for 20% off")
            assertThat(brandPromos).hasSize(1)
        }
    }

    private fun createPerShipmentMinimumCartWithPromo(
        inStockWholesalePriceCents: Long,
        preorderWholesalePriceCents: Long,
    ): RetailerUserTester {
        settingsMutator.writeSingleValue(ENABLE_SEPARATE_ORDER_MINIMUMS_RETAILER_261027, true)
        settingsMutator.writeSingleValue(ENABLE_ON_SALE_CART_PRIORITIZATION_261202, false)

        val brand = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(200_00L)
            .build()
        testSetupHelper.updateBrandMinimumPreferences(brand.token, PER_SHIP_DATE)
        testSetupHelper.createBrandPromoCollection(
            brandToken = brand.token,
            endAt = clock.currentDateTime().plusDays(10),
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(100_00L, USD),
                    discountBps = 10_00L,
                ),
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(350_00L, USD),
                    discountBps = 20_00L,
                ),
            ),
        )

        val inStockProduct = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPricesByWholesale(inStockWholesalePriceCents)
            .build(brand)
        val preorderProduct = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPricesByWholesale(preorderWholesalePriceCents)
            .makePreorderable(expectedShipWindowDays = 14)
            .build(brand)

        val retailerUser = retailerUserTesterFactory.create()
        retailerUser.addToCart(inStockProduct, preorderProduct)
        return retailerUser
    }
}
