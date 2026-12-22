package com.faire.carts.actions

import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.address.Country.USA
import com.faire.api.isNotFound
import com.faire.carts.CartSetting.MOBILE_FS_CART_BRAND_LEVEL_INTERACTIONS_260722
import com.faire.carts.CoreCartSetting.ENABLE_SEPARATE_ORDER_MINIMUMS_RETAILER_261027
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getSingleCartItem
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.singleAddedItemToken
import com.faire.carts.test.BrandBuilder
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.StringTranslator
import com.faire.product.setTimeForPreorderDates
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.carts.CartItemV2
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.carts.UpdateCartRequestV2.CartItemForUpdate
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping.PER_SHIP_DATE
import com.faire.proto.data.BrandShippingZone
import com.faire.proto.data.BrandShippingZone.ShippingRateCard
import com.faire.proto.data.BrandShippingZone.ShippingRateCard.ShippingRateTier
import com.faire.proto.data.BrandShippingZone.ShippingRateCard.WeightCondition
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.ProductOption
import com.faire.proto.data.StateOrProvince.USA_CA
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.measurements.MassUnit.POUNDS
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetCartShipmentGroupTest {
    @MiskTestModule
    val module = TestCartsAppModule()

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
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(MOBILE_FS_CART_BRAND_LEVEL_INTERACTIONS_260722, false)
    }

    @Test
    fun `brands with per-shipment minimums label each shipment`() {
        val (retailerUser, _) = createPerShipmentMinimumCart()

        val shipmentGroups = retailerUser.getCart().brandCarts.single().shipmentGroups

        assertThat(shipmentGroups.map { it.isPreorder to it.orderLabelFormatted }).containsExactly(
            false to "Shipment 1 of 2",
            true to "Shipment 2 of 2",
        )
    }

    @Test
    fun `per-shipment fields stay unset when the separate minimums toggle is off`() {
        val (retailerUser, _) = createPerShipmentMinimumCart(isToggleOn = false)

        val brandCart = retailerUser.getCart().brandCarts.single()

        assertThat(brandCart.shipmentGroups.map { listOf(it.identifier, it.orderLabelFormatted, it.minimumOrderAmount, it.isCheckoutEligible) })
            .hasSize(2)
            .allSatisfy { assertThat(it).containsOnlyNulls() }
        assertThat(brandCart.partialCheckoutMessage).isNull()
    }

    @Test
    fun `brands with per-shipment minimums send the partial-checkout notice when only some shipments check out`() {
        val (retailerUser, _) = createPerShipmentMinimumCart(inStockWholesalePriceCents = 150_00L)

        val brandCart = retailerUser.getCart().brandCarts.single()

        assertThat(brandCart.partialCheckoutMessage).isEqualTo(
            InformationMessage(
                messagePrefix = "Shipment 1 is ready to check out.",
                text = "One other shipment is under minimum.",
            ),
        )
    }

    @Test
    fun `brands with per-shipment minimums send no partial-checkout notice when every shipment is under minimum`() {
        val (retailerUser, _) = createPerShipmentMinimumCart()

        assertThat(retailerUser.getCart().brandCarts.single().partialCheckoutMessage).isNull()
    }

    private fun createPerShipmentMinimumCart(
        isToggleOn: Boolean = true,
        inStockWholesalePriceCents: Long? = null,
    ): Pair<RetailerUserTester, TestSetupProduct> {
        settingsMutator.writeSingleValue(ENABLE_SEPARATE_ORDER_MINIMUMS_RETAILER_261027, isToggleOn)
        val brand = brandBuilderProvider.get().build()
        testSetupHelper.updateBrandMinimumPreferences(brand.token, PER_SHIP_DATE)
        val inStockProduct = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .apply { inStockWholesalePriceCents?.let { setPricesByWholesale(it) } }
            .build(brand)
        val preorderProduct = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .makePreorderable(expectedShipWindowDays = 14)
            .build(brand)
        val retailerUser = retailerUserTesterFactory.create()
        retailerUser.addToCart(inStockProduct, preorderProduct)
        return retailerUser to inStockProduct
    }

    @Test
    @RunJobs
    fun `scheduled date without ats removed automatically`() {
        val brand = brandBuilderProvider.get().build()
        val p1 = productBuilderProvider.get().setUnitMultiplier(1L).makePreorderable().build(brand)
        val p2 = productBuilderProvider.get().setUnitMultiplier(1L).build(brand)

        val retailerUser = retailerUserTesterFactory.create()
        val cartToken = retailerUser.cartToken

        val futureDate = clock.currentDateTime().plusDays(20).millis
        val updatedCart = retailerUser.updateCart(
            cartToken = cartToken,
            request = UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand.token.id,
                        items = listOf(
                            CartItemForUpdate(
                                productOptionToken = p2.options.single().token.id,
                                quantity = 1L,
                            ),
                        ),
                        requestedShipDate = futureDate,
                    ),
                ),
            ),
        )

        val p2ItemToken = updatedCart.getSingleCartItem().token
        retailerUser.updateCart(
            cartToken = cartToken,
            request = UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand.token.id,
                        items = listOf(
                            CartItemForUpdate(
                                productOptionToken = p1.options.single().token.id,
                                quantity = 1L,
                            ),
                        ),
                        requestedShipDate = futureDate,
                    ),
                ),
            ),
        )
        retailerUser.updateCart(
            cartToken = cartToken,
            request = UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand.token.id,
                        items = listOf(
                            CartItemForUpdate(
                                token = p2ItemToken,
                                productOptionToken = p2.options.single().token.id,
                                quantity = 1L,
                            ),
                        ),
                    ),
                ),
            ),
        )

        val cart1 = retailerUser.getCart(cartToken = cartToken)
        assertThat(cart1.brandCarts.single().requestedShipDate)
            .isEqualTo(futureDate)

        val preorderCart = retailerUser.updateCart(
            cartToken = cartToken,
            request = UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand.token.id,
                        items = listOf(
                            CartItemForUpdate(
                                token = p2ItemToken,
                                productOptionToken = p2.options.single().token.id,
                                quantity = 0L,
                            ),
                        ),
                    ),
                ),
            ),
        )
        assertThat(preorderCart.brandCarts.single().requestedShipDate).isNull()

        // advance past old requestedShipDate
        clock.advance(21, TimeUnit.DAYS)

        val cart2 = retailerUser.getCart(cartToken = cartToken)
        assertThat(cart2.getSingleCartItem().productToken)
            .isEqualTo(p1.token.id)
    }

    @Test
    @RunJobs
    fun `can request ship date for a preorderable product when the cart has an available-to-ship option`() {
        val brand = brandBuilderProvider.get().setAllowsScheduledOrders(true).build()
        val preorderShipDate = clock.currentDateTime().plusMonths(2).setTimeForPreorderDates()
        val product = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .makePreorderable()
            .addProductOptionVariant(
                variationName = "style",
                variationValue = "ats",
                orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
            )
            .addProductOptionVariant(
                variationName = "style",
                variationValue = "preorder",
                orderabilityType = ProductOption.OrderabilityType.PREORDER,
                expectedShipDate = preorderShipDate,
                expectedShipWindowDays = 30,
            )
            .build(brand)
        val availableToShipOption = product.getOption("ats")
        val preorderOption = product.getOption("preorder")

        val retailerUser = retailerUserTesterFactory.create()
        val cartToken = retailerUser.cartToken
        val futureDate = clock.currentDateTime().plusDays(20).millis

        val updatedCart = retailerUser.updateCart(
            cartToken = cartToken,
            request = UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand.token.id,
                        items = listOf(
                            CartItemForUpdate(
                                productOptionToken = availableToShipOption.token.id,
                                quantity = 1L,
                            ),
                            CartItemForUpdate(
                                productOptionToken = preorderOption.token.id,
                                quantity = 1L,
                            ),
                        ),
                        requestedShipDate = futureDate,
                    ),
                ),
            ),
        )

        with(updatedCart.brandCarts.single()) {
            assertThat(requestedShipDate).isEqualTo(futureDate)
            assertThat(cartItems).hasSize(2)

            val availableToShipItemToken = cartItems.values
                .single { it.productOptionToken == availableToShipOption.token.id }.token!!
            val preorderItemToken = cartItems.values
                .single { it.productOptionToken == preorderOption.token.id }.token!!

            assertThat(shipmentGroups.single { it.cartItemTokens.contains(availableToShipItemToken) }.isPreorder)
                .isFalse()
            assertThat(shipmentGroups.single { it.cartItemTokens.contains(preorderItemToken) }.isPreorder)
                .isTrue()
        }
    }

    @Test
    @RunJobs
    fun `cannot set requestedShipDate without item for that brand in the cart`() {
        val brand = brandBuilderProvider.get().build()
        productBuilderProvider.get().setUnitMultiplier(1L).build(brand)

        val retailerUser = retailerUserTesterFactory.create()
        val cartToken = retailerUser.cartToken

        val futureDate = clock.currentDateTime().plusDays(20).millis

        assertThatThrownBy {
            retailerUser.updateCart(
                UpdateCartRequestV2(
                    requestedShipDates = mapOf(
                        brand.token.id to futureDate,
                    ),
                ),
                cartToken = cartToken,
            )
        }.isNotFound()
    }

    @Test
    fun `open-sizing items with mixed shipping should split shipment groups correctly`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()

        val now = clock.currentDateTime() // January 2016
        val firstShipDate = now.plusMonths(1).setTimeForPreorderDates()
        val secondShipDate = now.plusMonths(2).setTimeForPreorderDates()

        val mixedShippingOpenSizingProduct = productBuilderProvider.get()
            .addProductOptionVariant(
                variationName = "size",
                variationValue = "S",
                orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
            )
            .addProductOptionVariant(
                variationName = "size",
                variationValue = "M",
                orderabilityType = ProductOption.OrderabilityType.PREORDER,
                expectedShipDate = firstShipDate,
                expectedShipWindowDays = 30,
            )
            .addProductOptionVariant(
                variationName = "size",
                variationValue = "L",
                orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
            )
            .addProductOptionVariant(
                variationName = "size",
                variationValue = "XL",
                orderabilityType = ProductOption.OrderabilityType.PREORDER,
                expectedShipDate = secondShipDate,
                expectedShipWindowDays = 30,
            )
            .setPerStyleMinOrderQuantity(5L)
            .setUnitMultiplier(1L)
            .build(brand)

        // Add to cart
        val cartItems = listOf(
            CartItemV2(
                productOptionToken = mixedShippingOpenSizingProduct.options.first().token.id,
                quantity = 2L,
            ),
            CartItemV2(
                productOptionToken = mixedShippingOpenSizingProduct.options[1].token.id,
                quantity = 1L,
            ),
            CartItemV2(
                productOptionToken = mixedShippingOpenSizingProduct.options[2].token.id,
                quantity = 1L,
            ),
            CartItemV2(
                productOptionToken = mixedShippingOpenSizingProduct.options.last().token.id,
                quantity = 1L,
            ),
        )

        retailerUserTester.updateCart(cartItems)
        with(retailerUserTester.getCart()) {
            val brandCart = brandCarts.single()
            val brandCartItems = brandCart.cartItems.values.toList()

            assertThat(brandCartItems).hasSize(3)
            for (cartItem in brandCartItems) {
                assertThat(cartItem.type).isEqualTo(CartItemV2.Type.OPEN_SIZING)
            }

            val atsItem = brandCartItems.single { it.expectedShipDate == null }
            val februaryItem = brandCartItems.single { it.expectedShipDate == firstShipDate.millis }
            val marchItem = brandCartItems.single { it.expectedShipDate == secondShipDate.millis }

            // shipment group assertions
            assertThat(brandCart.shipmentGroups).hasSize(3)
            assertThat(brandCart.shipmentGroups.first().title).isEqualTo("Ships ASAP")
            assertThat(brandCart.shipmentGroups.first().cartItemTokens).isEqualTo(listOf(atsItem.token!!))
            assertThat(brandCart.shipmentGroups[1].title)
                .isEqualTo("Ships February 1, 2016")
            assertThat(brandCart.shipmentGroups[1].cartItemTokens).isEqualTo(listOf(februaryItem.token!!))
            assertThat(brandCart.shipmentGroups.last().title)
                .isEqualTo("Ships March 1, 2016")
            assertThat(brandCart.shipmentGroups.last().cartItemTokens).isEqualTo(listOf(marchItem.token!!))

            // ATS item assertions
            // assertThat(atsItem.styleGroupName).isEqualTo("(1) L, (2) S")
            assertThat(atsItem.displayQuantity).isEqualTo(3L)
            assertThat(atsItem.quantity).isEqualTo(3L)
            assertThat(atsItem.associatedCartItemTokens).hasSize(3)
            // default option prices are $20.00 per unit
            assertThat(atsItem.price).isEqualTo(moneyOf(20_00L, USD))
            assertThat(atsItem.totalPrice).isEqualTo(moneyOf(60_00L, USD))
            assertThat(atsItem.issues).isEmpty() // confirming no MOQ-related issues

            // February preorder assertions
            assertThat(februaryItem.styleGroupName).isEqualTo("(1) M")
            assertThat(februaryItem.displayQuantity).isEqualTo(1)
            assertThat(februaryItem.quantity).isEqualTo(1)
            assertThat(atsItem.associatedCartItemTokens).hasSize(3)
            assertThat(februaryItem.price).isEqualTo(moneyOf(20_00L, USD))
            assertThat(februaryItem.totalPrice).isEqualTo(moneyOf(20_00L, USD))
            assertThat(februaryItem.issues).isEmpty()
            assertThat(februaryItem.expectedShipDate).isEqualTo(firstShipDate.millis)
            assertThat(februaryItem.expectedShipWindowDays).isEqualTo(30L)

            // March preorder assertions
            assertThat(marchItem.styleGroupName).isEqualTo("(1) XL")
            assertThat(marchItem.displayQuantity).isEqualTo(1)
            assertThat(marchItem.quantity).isEqualTo(1)
            assertThat(atsItem.associatedCartItemTokens).hasSize(3)
            assertThat(marchItem.price).isEqualTo(moneyOf(20_00L, USD))
            assertThat(marchItem.totalPrice).isEqualTo(moneyOf(20_00L, USD))
            assertThat(marchItem.issues).isEmpty()
            assertThat(marchItem.expectedShipDate).isEqualTo(secondShipDate.millis)
            assertThat(marchItem.expectedShipWindowDays).isEqualTo(30L)
        }
    }

    @Test
    fun `shipment group updated title with preorder setting on`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()

        val now = clock.currentDateTime() // January 2016
        val firstShipDate = now.plusMonths(1)
        val secondShipDate = now.plusMonths(2)
        val thirdShipDate = now.plusDays(13)

        val mixedShippingOpenSizingProduct = productBuilderProvider.get()
            .addProductOptionVariant(
                variationName = "size",
                variationValue = "XS",
                orderabilityType = ProductOption.OrderabilityType.PREORDER,
                expectedShipDate = thirdShipDate,
                expectedShipWindowDays = 30,
            )
            .addProductOptionVariant(
                variationName = "size",
                variationValue = "S",
                orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
            )
            .addProductOptionVariant(
                variationName = "size",
                variationValue = "M",
                orderabilityType = ProductOption.OrderabilityType.PREORDER,
                expectedShipDate = firstShipDate,
                expectedShipWindowDays = 30,
            )
            .addProductOptionVariant(
                variationName = "size",
                variationValue = "L",
                orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
            )
            .addProductOptionVariant(
                variationName = "size",
                variationValue = "XL",
                orderabilityType = ProductOption.OrderabilityType.PREORDER,
                expectedShipDate = secondShipDate,
                expectedShipWindowDays = 30,
            )
            .setPerStyleMinOrderQuantity(5L)
            .setUnitMultiplier(1L)
            .build(brand)

        // Add to cart
        val cartItems = listOf(
            CartItemV2(
                productOptionToken = mixedShippingOpenSizingProduct.options.first().token.id,
                quantity = 2L,
            ),
            CartItemV2(
                productOptionToken = mixedShippingOpenSizingProduct.options[1].token.id,
                quantity = 1L,
            ),
            CartItemV2(
                productOptionToken = mixedShippingOpenSizingProduct.options[2].token.id,
                quantity = 1L,
            ),
            CartItemV2(
                productOptionToken = mixedShippingOpenSizingProduct.options.last().token.id,
                quantity = 1L,
            ),
        )

        retailerUserTester.updateCart(cartItems)
        with(retailerUserTester.getCart()) {
            val brandCart = brandCarts.single()
            // shipment group assertions
            assertThat(brandCart.shipmentGroups).hasSize(4)
            assertThat(brandCart.shipmentGroups.first().title).isEqualTo("Ships ASAP")
            assertThat(brandCart.shipmentGroups[1].title).isEqualTo("Ships January 14, 2016")
            assertThat(brandCart.shipmentGroups[2].title).isEqualTo("Ships February 1, 2016")
            assertThat(brandCart.shipmentGroups.last().title).isEqualTo("Ships March 1, 2016")
        }
    }

    @Test
    fun `ATS shipment group title display estimated ship date based on different lead time with preorder setting on`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brandWithoutLeadDay = testSetupHelper.createBrand()
        val brandWithNoLeadDay = testSetupHelper.createBrand(
            lowerBoundLeadTimeDays = 0L,
            upperBoundLeadTimeDays = 0L,
        )
        val brandWithSingleLeadDay = testSetupHelper.createBrand(
            lowerBoundLeadTimeDays = 1L,
            upperBoundLeadTimeDays = 1L,
            shipsFromAddress = USA_ADDRESS.copy(token = Token.generate<ADDRESS>().id),
        )
        val brandWithMultipleLeadDays = testSetupHelper.createBrand(
            lowerBoundLeadTimeDays = 3L,
            upperBoundLeadTimeDays = 3L,
            shipsFromAddress = USA_ADDRESS.copy(token = Token.generate<ADDRESS>().id),
        )
        val brandWithLeadTimeRange = testSetupHelper.createBrand(
            lowerBoundLeadTimeDays = 10L,
            upperBoundLeadTimeDays = 15L,
        )

        for (brand in setOf(
            brandWithoutLeadDay,
            brandWithNoLeadDay,
            brandWithSingleLeadDay,
            brandWithMultipleLeadDays,
            brandWithLeadTimeRange,
        )) {
            val product = testSetupHelper.publishProduct(brandToken = brand.token)
            val productOption = testSetupHelper.createProductOption(product.token)
            val preorderProductOption = testSetupHelper.createProductOption(
                product.token,
                expectedShipDate = clock.currentDateTime().plusMonths(1),
                expectedShipWindowDays = 7,
            )
            val cartItems = listOf(
                CartItemV2(
                    productOptionToken = productOption.token.id,
                    quantity = 2L,
                ),
                CartItemV2(
                    productOptionToken = preorderProductOption.token.id,
                    quantity = 5L,
                ),
            )
            retailerUserTester.updateCart(cartItems)
        }

        with(retailerUserTester.getCart().brandCarts) {
            assertThat(single { it.brandToken == brandWithoutLeadDay.token.id }.shipmentGroups.first().title).isEqualTo("Ships ASAP")
            assertThat(single { it.brandToken == brandWithoutLeadDay.token.id }.shipmentGroups[1].title).isEqualTo("Ships February 1, 2016")
            assertThat(single { it.brandToken == brandWithNoLeadDay.token.id }.shipmentGroups.first().title).isEqualTo("Ships Today")
            assertThat(single { it.brandToken == brandWithNoLeadDay.token.id }.shipmentGroups[1].title).isEqualTo("Ships February 1, 2016")
            assertThat(single { it.brandToken == brandWithSingleLeadDay.token.id }.shipmentGroups.first().title).isEqualTo("Ships within 1 day")
            assertThat(single { it.brandToken == brandWithSingleLeadDay.token.id }.shipmentGroups[1].title).isEqualTo("Ships February 1, 2016")
            assertThat(single { it.brandToken == brandWithMultipleLeadDays.token.id }.shipmentGroups.first().title).isEqualTo(
                "Ships within 3 days",
            )
            assertThat(single { it.brandToken == brandWithMultipleLeadDays.token.id }.shipmentGroups[1].title).isEqualTo("Ships February 1, 2016")
            assertThat(single { it.brandToken == brandWithLeadTimeRange.token.id }.shipmentGroups.first().title).isEqualTo("Ships in 10-15 days")
            assertThat(single { it.brandToken == brandWithLeadTimeRange.token.id }.shipmentGroups[1].title).isEqualTo("Ships February 1, 2016")
        }
    }

    @Test
    fun `supportsGuaranteedShipping is set correctly`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand1 = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        val product1 = testSetupHelper.publishProduct(brandToken = brand1.token, unitMultiplier = 10L)
        val productOption1 = testSetupHelper.createProductOption(productToken = product1.token)

        val brand2 = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 400_00L)
        val product2 = testSetupHelper.publishProduct(brandToken = brand2.token, unitMultiplier = 1L)
        val productOption2 = testSetupHelper.createProductOption(productToken = product2.token)

        val shippingRateCard = ShippingRateCard(
            cardPricingType = ShippingRateCard.CardPricingType.FLAT_RATE_RULES,
            shippingRateTiers = listOf(
                ShippingRateTier(
                    pricingInfo = ShippingRateCard.PricingInfo(
                        pricingType = ShippingRateCard.RateTierPricingType.FLAT_RATE_TIER,
                        flatRatePricing = moneyOf(50_00L, CurrencyUnit.USD),
                    ),
                    weightCondition = WeightCondition(minValue = 0f, massUnit = POUNDS),
                ),
            ),
        )
        testSetupHelper.createShippingRegion(
            country = USA,
            stateOrProvince = USA_CA,
        )
        testSetupHelper.createBrandShippingZone(
            brandToken = brand2.token,
            shippingRateCard = shippingRateCard,
            shippingRegions = listOf(
                BrandShippingZone.GeographyShippingZone.ShippingRegion(ISO3166Alpha3.USA, USA_CA),
            ),
            freeShippingThreshold = moneyOf(100_00L, CurrencyUnit.USD),
        )

        val cartToken = retailerUserTester.cartToken
        retailerUserTester.addToCart(
            product = product1,
            productOption = productOption1,
            quantity = 30L,
        )

        retailerUserTester.addToCart(
            product = product2,
            productOption = productOption2,
            quantity = 100L,
        )

        with(retailerUserTester.getCart(cartToken)) {
            assertThat(brandCarts).hasSize(2)
            assertThat(brandCarts.single { it.brandToken == brand1.token.id }.supportsGuaranteedShipping)
                .isFalse()
            assertThat(brandCarts.single { it.brandToken == brand2.token.id }.supportsGuaranteedShipping)
                .isTrue()
        }
    }

    @Test
    fun `estimated get by date on shipment group is translated`() {
        val retailerUser = retailerUserTesterFactory.create(localeKey = FRENCH)

        val brand = testSetupHelper.createBrand(leadTimeDays = 3)
        val expectedShipDate = clock.currentDateTime().plusMonths(1)
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token, expectedShipDate = expectedShipDate)
        retailerUser.addToCart(product, productOption)

        assertThat(retailerUser.getCart().brandCarts.single().shipmentGroups.single().estimatedGetByDateRangeFormatted)
            // Expected to ship 1 month after Jan 1 (Feb 1), and default shipping estimate is 0-7 days, so delivery is Feb 1-8
            .isEqualTo(stringTranslator.get(FRENCH, "cart.est_delivery", "1‑8 févr."))
    }

    @Test
    fun `open-sizing tile stays visible and consistent with its shipment group when one sibling option is individually out of stock`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()

        val product = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPerStyleMinOrderQuantity(1L)
            .addProductOptionVariant(variationName = "size", variationValue = "S")
            .addProductOptionVariant(variationName = "size", variationValue = "M")
            .build(brand)
        val optionS = product.getOption("S")
        val optionM = product.getOption("M")

        // Add each option in its own request so we can learn the cart item token assigned to each,
        // and thereby control which one sorts first lexicographically - the pre-fix "identifying
        // item" selection (CartItemExtensions.getIdentifyingCartItem) has no availability awareness
        // and just picks whichever cart item token sorts first.
        val tokenS = retailerUser.updateCart(
            cartToken = retailerUser.cartToken,
            request = UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand.token.id,
                        items = listOf(CartItemForUpdate(productOptionToken = optionS.token.id, quantity = 1L)),
                    ),
                ),
            ),
        ).singleAddedItemToken()
        val tokenM = retailerUser.updateCart(
            cartToken = retailerUser.cartToken,
            request = UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand.token.id,
                        items = listOf(CartItemForUpdate(productOptionToken = optionM.token.id, quantity = 1L)),
                    ),
                ),
            ),
        ).singleAddedItemToken()

        // Drive out of stock whichever option's cart item token would have been picked as the
        // "identifying" item pre-fix (the lexicographically-smallest token), leaving the other
        // sibling in stock and MOQ-compliant.
        val identifyingOption = if (tokenS.id < tokenM.id) optionS else optionM
        val survivingOption = if (identifyingOption == optionS) optionM else optionS
        testSetupHelper.setProductOptionAvailableQuantity(identifyingOption, InventoryQuantity.Quantity(0))

        val brandCart = retailerUser.getCart(cartToken = retailerUser.cartToken).brandCarts.single()

        val tile = brandCart.cartItems.values.singleOrNull { it.productToken == product.token.id }
        assertThat(tile).isNotNull()
        assertThat(brandCart.removedCartItems.values.map { it.productToken }).doesNotContain(product.token.id)
        assertThat(tile!!.productOptionToken).isEqualTo(survivingOption.token.id)

        val allShipmentGroupTokens = brandCart.shipmentGroups.flatMap { it.cartItemTokens }
        assertThat(allShipmentGroupTokens).contains(tile.token)
    }
}
