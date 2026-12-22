package com.faire.carts.actions

import com.faire.brands.BrandEvent
import com.faire.carts.CartSetting.MOBILE_FS_CART_BRAND_LEVEL_INTERACTIONS_260722
import com.faire.carts.CoreCartSetting.ENABLE_SEPARATE_ORDER_MINIMUMS_RETAILER_261027
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.singleAddedItemToken
import com.faire.carts.test.BrandBuilder
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping.PER_SHIP_DATE
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit.MINUTES

private const val BRAND_MINIMUM_CENTS = 100_00L
private const val CASE_WHOLESALE_CENTS = 20_00L

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetCartFeaturedShipmentTest {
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

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(MOBILE_FS_CART_BRAND_LEVEL_INTERACTIONS_260722, false)
        settingsMutator.writeSingleValue(ENABLE_SEPARATE_ORDER_MINIMUMS_RETAILER_261027, true)
        brand = brandBuilderProvider.get().setFirstOrderMinimumAmountCents(BRAND_MINIMUM_CENTS).build()
        testSetupHelper.updateBrandMinimumPreferences(brand.token, PER_SHIP_DATE)
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `removing an item counts as modifying its shipment`() {
        retailerUser.addToCart(inStockProduct())
        val removedItemToken = retailerUser.addToCart(inStockProduct()).singleAddedItemToken()
        clock.advance(5, MINUTES)
        retailerUser.addToCart(preorderProduct())
        clock.advance(5, MINUTES)

        retailerUser.removeFromCart(removedItemToken)
        retailerUser.visitId = "visit-id::2"

        assertThat(isFeaturedShipmentPreorder()).isFalse()
    }

    @Test
    fun `a fresh load in the same visit features the shipment the retailer last edited`() {
        retailerUser.addToCart(inStockProduct(), cases = 6L)
        clock.advance(5, MINUTES)
        retailerUser.addToCart(preorderProduct())

        assertThat(isFeaturedShipmentPreorder()).isTrue()
    }

    private fun isFeaturedShipmentPreorder(): Boolean {
        val brandCart = retailerUser.getCart().brandCarts.single()
        assertThat(brandCart.shipmentGroups).hasSize(2)
        return brandCart.shipmentGroups.single { it.identifier == brandCart.featuredShipmentGroupIdentifier }.isPreorder!!
    }

    private fun inStockProduct(): TestSetupProduct {
        return productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPricesByWholesale(CASE_WHOLESALE_CENTS)
            .build(brand)
    }

    private fun preorderProduct(): TestSetupProduct {
        return productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPricesByWholesale(CASE_WHOLESALE_CENTS)
            .makePreorderable(expectedShipWindowDays = 14)
            .build(brand)
    }
}
