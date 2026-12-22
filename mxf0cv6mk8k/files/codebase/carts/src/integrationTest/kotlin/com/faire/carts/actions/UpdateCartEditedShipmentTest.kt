package com.faire.carts.actions

import com.faire.TestInalyticsServiceClient
import com.faire.brands.BrandEvent
import com.faire.carts.CartSetting.MOBILE_FS_CART_BRAND_LEVEL_INTERACTIONS_260722
import com.faire.carts.CoreCartSetting.ENABLE_ONE_SHIPMENT_PER_SHIP_DATE_RETAILER_261103
import com.faire.carts.CoreCartSetting.ENABLE_SEPARATE_ORDER_MINIMUMS_RETAILER_261027
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.proto.AddOrIncrementCartItemsRequest.IncrementItem
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.singleAddedItemToken
import com.faire.carts.test.BrandBuilder
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.proto.carts.ShipmentGroup
import com.faire.proto.carts.UpdateCartRequestV2.CartItemForUpdate
import com.faire.proto.carts.UpdateCartResponseV2
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping.PER_SHIP_DATE
import com.faire.proto.user_event_types.CartShipmentUpdateEvent
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class UpdateCartEditedShipmentTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var inalyticsServiceClient: TestInalyticsServiceClient

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var inStockProduct: TestSetupProduct
    private lateinit var preorderProduct: TestSetupProduct
    private lateinit var laterPreorderProduct: TestSetupProduct
    private lateinit var samePreorderProduct: TestSetupProduct
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(MOBILE_FS_CART_BRAND_LEVEL_INTERACTIONS_260722, false)
        settingsMutator.writeSingleValue(ENABLE_SEPARATE_ORDER_MINIMUMS_RETAILER_261027, true)
        // The minimum is $100 and each case is $20
        brand = brandBuilderProvider.get().setFirstOrderMinimumAmountCents(100_00L).build()
        testSetupHelper.updateBrandMinimumPreferences(brand.token, PER_SHIP_DATE)
        inStockProduct = productBuilderProvider.get().setUnitMultiplier(1L).setPricesByWholesale(20_00L).build(brand)
        preorderProduct = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPricesByWholesale(20_00L)
            .makePreorderable(expectedShipWindowDays = 14)
            .build(brand)
        samePreorderProduct = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPricesByWholesale(20_00L)
            .makePreorderable(expectedShipWindowDays = 14)
            .build(brand)
        laterPreorderProduct = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPricesByWholesale(20_00L)
            .makePreorderable(expectedShipDate = clock.currentDateTime().plusDays(60), expectedShipWindowDays = 14)
            .build(brand)
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `an add features the edited shipment even when another shipment is above minimum`() {
        retailerUser.addToCart(inStockProduct, cases = 6L)

        val response = retailerUser.addToCart(preorderProduct)

        assertThat(response.featuredProductToken()).isEqualTo(preorderProduct.token.id)
        assertThat(response.brandCarts.single().amountBelowMinimum).isEqualTo(moneyOf(80_00L, USD))
        assertThat(response.updatedBrandData.single().updatedShipmentGroup).isEqualTo(response.featuredShipmentGroup())
        assertThat(response.updatedBrandData.single().justReachedMinimum).isFalse()
    }

    @Test
    fun `a quantity change that takes the edited shipment over the minimum just reached it`() {
        retailerUser.addToCart(inStockProduct, cases = 6L)
        val preorderItemToken = retailerUser.addToCart(preorderProduct, cases = 3L).singleAddedItemToken()

        val updated = retailerUser.updateCart(preorderItemToken, quantity = 5L).updatedBrandData.single()

        assertThat(updated.updatedShipmentGroup?.isPreorder).isTrue()
        assertThat(updated.justReachedMinimum).isTrue()
    }

    @Test
    fun `an add logs a shipment update event for the edited shipment below the minimum`() {
        retailerUser.addToCart(inStockProduct, cases = 6L)
        inalyticsServiceClient.clearCapturedEvents()

        val response = retailerUser.addToCart(preorderProduct)

        val event = shipmentUpdateEvents().single()
        val shipmentGroup = response.updatedBrandData.single().updatedShipmentGroup!!
        assertThat(event.brandToken).isEqualTo(brand.token.id)
        assertThat(event.cartToken).isEqualTo(response.token)
        assertThat(event.shipmentGroupIdentifier).isEqualTo(shipmentGroup.identifier)
        assertThat(event.isPreorder).isTrue()
        assertThat(event.expectedShipDate).isEqualTo(shipmentGroup.expectedShipDate)
        assertThat(event.isMinimumMet).isFalse()
    }

    @Test
    fun `a quantity change that takes the edited shipment over the minimum logs a minimum met shipment update event`() {
        retailerUser.addToCart(inStockProduct, cases = 6L)
        val preorderItemToken = retailerUser.addToCart(preorderProduct, cases = 3L).singleAddedItemToken()
        inalyticsServiceClient.clearCapturedEvents()

        retailerUser.updateCart(preorderItemToken, quantity = 5L)

        val event = shipmentUpdateEvents().single()
        assertThat(event.isPreorder).isTrue()
        assertThat(event.isMinimumMet).isTrue()
    }

    @Test
    fun `removing the only item of a shipment features the fresh-load shipment`() {
        val preorderItemToken = createThreeShipmentCart()

        val response = retailerUser.removeFromCart(preorderItemToken)

        assertThat(response.featuredProductToken()).isEqualTo(laterPreorderProduct.token.id)
    }

    @Test
    fun `removing the only item of a shipment logs the emptied shipment instead of the featured one`() {
        val preorderItemToken = createThreeShipmentCart()
        inalyticsServiceClient.clearCapturedEvents()

        val response = retailerUser.removeFromCart(preorderItemToken)

        val event = shipmentUpdateEvents().single()
        val featuredGroup = response.updatedBrandData.single().updatedShipmentGroup!!
        assertThat(event.shipmentGroupIdentifier).isNotEqualTo(featuredGroup.identifier)
        assertThat(event.isPreorder).isTrue()
        assertThat(event.isMinimumMet).isFalse()
    }

    @Test
    fun `a reorder add-to-cart returns the edited shipment`() {
        retailerUser.addToCart(inStockProduct, cases = 6L)

        val response = retailerUser.addOrIncrementCartItems(
            cartToken = retailerUser.cartToken,
            items = listOf(
                IncrementItem(
                    brandToken = preorderProduct.productEvent.brandToken.id,
                    productToken = preorderProduct.token.id,
                    productOptionToken = preorderProduct.options.single().token.id,
                    quantityIncrease = 5,
                ),
            ),
        )

        val updated = response.updateCartResponse!!.updatedBrandData.single()
        assertThat(updated.updatedShipmentGroup?.isPreorder).isTrue()
        assertThat(updated.justReachedMinimum).isTrue()
    }

    @Test
    fun `brands without per-shipment minimums have no updated shipment`() {
        val optedOutBrand = brandBuilderProvider.get().setFirstOrderMinimumAmountCents(100_00L).build()
        val product = productBuilderProvider.get().setUnitMultiplier(1L).setPricesByWholesale(20_00L).build(optedOutBrand)

        val updated = retailerUser.addToCart(product, cases = 6L).updatedBrandData.single()

        assertThat(updated.updatedShipmentGroup).isNull()
        assertThat(updated.justReachedMinimum).isTrue()
    }

    @Test
    fun `removing one of a shipment's items features that shipment`() {
        val preorderItemToken = createThreeShipmentCart(samePreorderProduct)

        val response = retailerUser.removeFromCart(preorderItemToken)

        assertThat(response.featuredProductToken()).isEqualTo(samePreorderProduct.token.id)
    }

    @Test
    fun `saving one of a shipment's items for later features that shipment`() {
        val preorderItemToken = createThreeShipmentCart(samePreorderProduct)

        val response = setSavedForLater(preorderItemToken.id, savedForLater = true)

        assertThat(response.featuredProductToken()).isEqualTo(samePreorderProduct.token.id)
    }

    @Test
    fun `removing one of a started preorder shipment's items features that shipment`() {
        settingsMutator.writeSingleValue(ENABLE_ONE_SHIPMENT_PER_SHIP_DATE_RETAILER_261103, true)
        val startedPreorderProduct = startedPreorderProduct()
        val otherStartedPreorderProduct = startedPreorderProduct()
        val response = retailerUser.updateCart(
            listOf(
                itemForUpdate(inStockProduct, 1L),
                itemForUpdate(laterPreorderProduct, 6L),
                itemForUpdate(startedPreorderProduct, 1L),
                itemForUpdate(otherStartedPreorderProduct, 1L),
            ),
        )
        val startedItemToken = response.brandCarts.single().cartItems.values
            .single { it.productToken == startedPreorderProduct.token.id }.token!!.toToken<CART_ITEM>()

        val removed = retailerUser.removeFromCart(startedItemToken)

        assertThat(removed.featuredProductToken()).isEqualTo(otherStartedPreorderProduct.token.id)
    }

    private fun startedPreorderProduct(): TestSetupProduct {
        return productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPricesByWholesale(20_00L)
            .makePreorderable(expectedShipDate = clock.currentDateTime().minusDays(5), expectedShipWindowDays = 30)
            .build(brand)
    }

    private fun createThreeShipmentCart(vararg otherPreorderProducts: TestSetupProduct): Token<CART_ITEM> {
        val response = retailerUser.updateCart(
            listOf(itemForUpdate(inStockProduct, 1L), itemForUpdate(laterPreorderProduct, 6L), itemForUpdate(preorderProduct, 1L)) +
                otherPreorderProducts.map { itemForUpdate(it, 1L) },
        )
        return response.brandCarts.single().cartItems.values.single { it.productToken == preorderProduct.token.id }.token!!.toToken()
    }

    private fun setSavedForLater(cartItemToken: String, savedForLater: Boolean): UpdateCartResponseV2 {
        return retailerUser.updateCart(
            listOf(CartItemForUpdate(token = cartItemToken, quantity = 1L, savedForLater = savedForLater)),
        )
    }

    private fun itemForUpdate(product: TestSetupProduct, quantity: Long): CartItemForUpdate = CartItemForUpdate(
        productToken = product.token.id,
        productOptionToken = product.options.single().token.id,
        brandToken = product.productEvent.brandToken.id,
        quantity = quantity,
    )

    private fun UpdateCartResponseV2.featuredShipmentGroup(): ShipmentGroup {
        val brandCart = brandCarts.single()
        return brandCart.shipmentGroups.single { it.identifier == brandCart.featuredShipmentGroupIdentifier }
    }

    private fun UpdateCartResponseV2.featuredProductToken(): String? {
        val featuredItemToken = featuredShipmentGroup().cartItemTokens.single()
        return brandCarts.single().cartItems.getValue(featuredItemToken).productToken
    }

    private fun shipmentUpdateEvents(): List<CartShipmentUpdateEvent> {
        return inalyticsServiceClient.getAllCapturedEventRequests().mapNotNull { it.eventModel?.cartShipmentUpdateEvent }
    }
}
