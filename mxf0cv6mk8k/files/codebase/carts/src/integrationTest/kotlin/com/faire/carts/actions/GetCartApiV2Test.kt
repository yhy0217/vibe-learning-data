package com.faire.carts.actions

import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.address.Country.CAN
import com.faire.address.Country.GBR
import com.faire.address.Country.USA
import com.faire.address.RetailerRegions.CHE_RETAILER_REGION
import com.faire.address.RetailerRegions.NOR_RETAILER_REGION
import com.faire.address.RetailerRegions.USA_RETAILER_REGION
import com.faire.api.isNotFound
import com.faire.api.isUnauthorized
import com.faire.badges.BadgeTestUtils
import com.faire.badges.FakeBadgeFetcher
import com.faire.badges.FakeBadgeModule
import com.faire.carts.MembershipTestUtils
import com.faire.carts.PrePackTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItems
import com.faire.carts.getSingleCartItem
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.BrandBuilder
import com.faire.carts.test.ProductBuilder
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.cache.TestCacheInvalidator
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.money.withOriginalAmount
import com.faire.core.session.RequestInformation.Companion.ACCEPT_CURRENCY_HEADER_NAME
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.events.GlobalHolidayEvent
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.money.FakeConversionRateRetriever
import com.faire.product.ProductDescriptionSettings.PRODUCT_TEXT_CAPITALIZATION_ENABLED_FOR_RETAILER_220613
import com.faire.proto.badges.Badge.BadgeType.FAIRE_BESTSELLER
import com.faire.proto.badges.Badge.BadgeType.PREVIOUSLY_ORDERED
import com.faire.proto.carts.BrandCartV2.State.BELOW_MINIMUM
import com.faire.proto.carts.BrandCartV2.State.READY_FOR_CHECKOUT
import com.faire.proto.carts.BrandCartsSortBy
import com.faire.proto.carts.CartItemV2
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.carts.UpdateCartRequestV2.CartItemForUpdate
import com.faire.proto.data.Brand
import com.faire.proto.data.FreeShippingInformation
import com.faire.proto.data.FreeShippingReason
import com.faire.proto.data.Product.NonReturnableReason.FACE_MASK
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType
import com.faire.proto.languages.Language.FRA
import com.faire.recommendations.activity.UserInteractionEvent
import com.faire.retailers.insider.MembershipEligibility
import com.faire.settings.SettingsMutator
import com.faire.test.ReusableModules
import com.faire.test.RunJobs
import com.google.common.net.HttpHeaders
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeUnit.MINUTES

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetCartApiV2Test {
    @MiskTestModule
    val module = ReusableModules.combine(TestCartsAppModule(), FakeBadgeModule)

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var membershipUtils: MembershipTestUtils

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var prePackTestUtils: PrePackTestUtils

    @Inject
    private lateinit var badgeTestUtils: BadgeTestUtils

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var cacheInvalidator: TestCacheInvalidator

    @Inject
    private lateinit var badgeFetcher: FakeBadgeFetcher

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var conversionRateRetriever: FakeConversionRateRetriever

    @Test
    fun `getCart emits a user interaction event`() {
        val retailerUser = retailerUserTesterFactory.create()
        val cartToken = retailerUser.cartToken

        retailerUser.getCart(cartToken, listOf())

        assertThat(eventBus.takeEvents<UserInteractionEvent>().single().userInteraction.cartInteraction!!.cartToken)
            .isEqualTo(cartToken.id)
    }

    @Test
    fun `make sure cart interactions is not recorded for dark reads`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        actionScopedRequestInformationProvider.withRequestInformationOverride(
            headers = mapOf("X-FAIRE-PERF-DARK" to "DEFAULT"),
        ) {
            retailerUserTester.getCart()
            assertThat(eventBus.takeEvents<UserInteractionEvent>()).isEmpty()
        }
    }

    @Test
    fun `cart access is checked properly`() {
        val retailerUserTester1 = retailerUserTesterFactory.create()
        val retailerUserTester2 = retailerUserTesterFactory.create()
        val cartToken2 = retailerUserTester2.cartToken

        assertThatThrownBy {
            retailerUserTester1.getCart("c_does_not_exist".toToken())
        }.isNotFound()

        assertThatThrownBy {
            retailerUserTester1.getCart(cartToken2)
        }.isUnauthorized()
    }

    @Test
    fun `retailers can fetch their cart`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        val product = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)

        val cartToken = retailerUserTester.cartToken
        val emptyCart = retailerUserTester.getCart(cartToken)
        assertThat(emptyCart.brandCarts).isEmpty()
        assertThat(emptyCart.token).isEqualTo(cartToken.id)

        retailerUserTester.addToCart(product, productOption, 30L)

        assertThat(retailerUserTester.getCart(cartToken).brandCarts.single().brandToken).isEqualTo(brand.token.id)

        with(retailerUserTester.getCart(cartToken, listOf(brand.token)).brandCarts.single()) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(state).isEqualTo(READY_FOR_CHECKOUT)
            assertThat(cartItems.values.single().productToken).isEqualTo(product.token.id)
            assertThat(shipmentGroups.single().cartItemTokens.single()).isEqualTo(cartItems.values.single().token)
            assertThat(minimumOrderAmount).isEqualTo(moneyOf(200_00L, USD))
            assertThat(total).isEqualTo(moneyOf(300_00L, USD))
            assertThat(originalTotal).isNull()
            assertThat(availableToShipTotal).isEqualTo(moneyOf(300_00L, USD))
            assertThat(cartItems.values.single().issues).isEmpty()
        }

        with(retailerUserTester.getCart(cartToken, listOf("b_does_not_exist".toToken()))) {
            assertThat(brandCarts).isEmpty()
        }
    }

    @Test
    fun `retailers can fetch their cart with product brand promo`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        val product = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)

        testSetupHelper.createProductBrandPromo(
            productToken = product.token,
            brandToken = brand.token,
            discountBps = 10_00L,
        )

        val cartToken = retailerUserTester.cartToken
        val emptyCart = retailerUserTester.getCart(cartToken)
        assertThat(emptyCart.brandCarts).isEmpty()
        assertThat(emptyCart.token).isEqualTo(cartToken.id)

        retailerUserTester.addToCart(product, productOption, 30L)

        assertThat(retailerUserTester.getCart(cartToken).brandCarts.single().brandToken).isEqualTo(brand.token.id)

        with(retailerUserTester.getCart(cartToken, listOf(brand.token)).brandCarts.single()) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(state).isEqualTo(READY_FOR_CHECKOUT)
            assertThat(cartItems.values.single().productToken).isEqualTo(product.token.id)
            assertThat(shipmentGroups.single().cartItemTokens.single()).isEqualTo(cartItems.values.single().token)
            assertThat(minimumOrderAmount).isEqualTo(moneyOf(200_00L, USD))
            assertThat(total).isEqualTo(moneyOf(270_00L, USD))
            assertThat(originalTotal).isNull()
            assertThat(availableToShipTotal).isEqualTo(moneyOf(270_00L, USD))
            assertThat(cartItems.values.single().issues).isEmpty()
        }

        with(retailerUserTester.getCart(cartToken, listOf("b_does_not_exist".toToken()))) {
            assertThat(brandCarts).isEmpty()
        }

        with(retailerUserTester.getCart(cartToken, listOf(brand.token)).brandCarts.single()) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(state).isEqualTo(READY_FOR_CHECKOUT)
            assertThat(cartItems.values.single().productToken).isEqualTo(product.token.id)
            assertThat(shipmentGroups.single().cartItemTokens.single()).isEqualTo(cartItems.values.single().token)
            assertThat(minimumOrderAmount).isEqualTo(moneyOf(200_00L, USD))
            assertThat(total).isEqualTo(moneyOf(270_00L, USD))
            assertThat(originalTotal).isNull()
            assertThat(availableToShipTotal).isEqualTo(moneyOf(270_00L, USD))
            assertThat(cartItems.values.single().issues).isEmpty()
        }
    }

    @Test
    fun `retailer fetches cart with product with backorders`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(
            productToken = product.token,
            availableUnits = -20,
        )

        val cartToken = retailerUserTester.cartToken
        retailerUserTester.addToCart(product, productOption, 30L)

        val cart = retailerUserTester.getCart(cartToken, brandTokens = listOf(brand.token))
        val brandCart = cart.brandCarts.single()
        assertThat(brandCart.cartItems).isEmpty()
        assertThat(brandCart.removedCartItems.values.single().productToken).isEqualTo(product.token.id)
    }

    @Test
    fun `retailer can get cart brand they have no items for without error with insiderInformationMessages enabled`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        val brand2 = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(
            productToken = product.token,
            availableUnits = -20,
        )

        val cartToken = retailerUserTester.cartToken
        retailerUserTester.addToCart(product, productOption, 30L)

        val result = retailerUserTester.getCart(
            cartToken = cartToken,
            brandTokens = listOf(brand2.token),
        )
        assertThat(result.brandCarts).isEmpty()
    }

    @Test
    fun `retailers can fetch their cart with prepacks`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val (product, productOptions) = prePackTestUtils.makeProductWithVariations(
            brandToken = brand.token,
            variations = listOf(
                ProductVariation("color", "red", type = ProductVariationType.COLOR),
                ProductVariation("size", "small", type = ProductVariationType.SIZE),
                ProductVariation("size", "medium", type = ProductVariationType.SIZE),
                ProductVariation("size", "large", type = ProductVariationType.SIZE),
            ),
        )

        val prepack = prePackTestUtils.makePrePackFrom2OptionProduct(product, productOptions[0], productOptions[1])

        retailerUserTester.addPrePackToCart(prepack.token)

        val cartToken = retailerUserTester.cartToken
        with(retailerUserTester.getCart(cartToken)) {
            val brandCart = brandCarts.single()
            assertThat(brandCart.brandToken).isEqualTo(brand.token.id)
            assertThat(brandCart.cartItems.values.single().productToken).isEqualTo(product.token.id)
            assertThat(brandCart.shipmentGroups.single().cartItemTokens.single())
                .isEqualTo(brandCart.cartItems.values.single().token)
            assertThat(brandCart.minimumOrderAmount).isEqualTo(moneyOf(100_00, USD))
            assertThat(brandCart.total).isEqualTo(moneyOf(80_00L, USD))
            assertThat(brandCart.originalTotal).isNull()
            assertThat(brandCart.availableToShipTotal).isEqualTo(moneyOf(80_00L, USD))
            assertThat(brandCart.cartItems.values.single().issues).isEmpty()

            val cartItem = brandCart.cartItems.values.single()
            assertThat(cartItem.productToken).isEqualTo(product.token.id)
            assertThat(cartItem.productCollectionToken).isEqualTo(prepack.token.id)
            assertThat(cartItem.productOptionToken).isEqualTo(prepack.token.id)
            assertThat(cartItem.name).isEqualTo(product.name)
            assertThat(cartItem.totalPrice).isEqualTo(moneyOf(80_00L, USD))
            assertThat(cartItem.price).isEqualTo(moneyOf(80_00L, USD))
            assertThat(cartItem.includesTester).isFalse()
            assertThat(cartItem.minOrderQuantity).isEqualTo(1)
            assertThat(cartItem.type).isEqualTo(CartItemV2.Type.PREPACK)
            assertThat(cartItem.issues).isEmpty()
            assertThat(cartItem.styleGroupName).isEqualTo("Prepack 2–2; small–medium")
            assertThat(cartItem.styleName).isEqualTo("red")
            assertThat(cartItem.quantity).isEqualTo(1)
            assertThat(cartItem.displayQuantity).isEqualTo(1)
        }
    }

    @Test
    fun `retailers can fetch their cart with multiple brands`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand1 = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        val product1 = testSetupHelper.publishProduct(brandToken = brand1.token, unitMultiplier = 10L)
        val productOption1 = testSetupHelper.createProductOption(productToken = product1.token)

        val brand2 = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 400_00L)
        val product2 = testSetupHelper.publishProduct(brandToken = brand2.token, unitMultiplier = 1L)
        val productOption2 = testSetupHelper.createProductOption(productToken = product2.token)

        // Setup Insider Membership
        membershipUtils.configureAllMembershipBuckets()
        membershipUtils.enrollInInsider(retailerUserTester.retailerToken, MembershipEligibility.NAM_V4_LOW)
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerUserTester.retailerToken,
            brand1.token,
            freeShippingReason = FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP3_NEW_ARRIVAL_OR_EXCLUSIVE,
        )
        val cartToken = retailerUserTester.cartToken
        val emptyCart = retailerUserTester.getCart(cartToken)
        with(emptyCart) {
            assertThat(brandCarts).isEmpty()
            assertThat(token).isEqualTo(cartToken.id)
        }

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
        }

        with(retailerUserTester.getCart(cartToken, listOf(brand1.token))) {
            val brandCart = brandCarts.single()
            assertThat(brandCart.brandToken).isEqualTo(brand1.token.id)
            assertThat(brandCart.state).isEqualTo(READY_FOR_CHECKOUT)
            assertThat(brandCart.cartItems.values.single().productToken).isEqualTo(product1.token.id)
            assertThat(brandCart.shipmentGroups.single().cartItemTokens.single())
                .isEqualTo(brandCart.cartItems.values.single().token)
            assertThat(brandCart.minimumOrderAmount).isEqualTo(moneyOf(200_00L, USD))
            assertThat(brandCart.total).isEqualTo(moneyOf(300_00L, USD))
            assertThat(brandCart.originalTotal).isNull()
            assertThat(brandCart.availableToShipTotal).isEqualTo(moneyOf(300_00L, USD))
            assertThat(brandCart.cartItems.values.single().issues).isEmpty()
            assertThat(brandCart.freeShippingReason).isEqualTo(FreeShippingReason.SELECT_FREE_SHIPPING)
        }
    }

    @Test
    // Adapted from `text capitalization filter works in CartItemV2 proto` in ProductTextCapitalizationFilterTest
    fun `product names are auto-capitalized based on setting`() {
        val retailerUser = retailerUserTesterFactory.create()

        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            name = "product name",
            translatedNames = mapOf(FRENCH to "french product name"),
        )
        val productOption = testSetupHelper.createProductOption(productToken = product.token)

        retailerUser.addToCart(product, productOption)

        assertThat(retailerUser.getCart().getSingleCartItem().name).isEqualTo("product name")

        settingsMutator.writeSingleValue(PRODUCT_TEXT_CAPITALIZATION_ENABLED_FOR_RETAILER_220613, true)

        assertThat(retailerUser.getCart().getSingleCartItem().name).isEqualTo("Product Name")

        retailerUser.setLanguage(FRA)

        assertThat(retailerUser.getCart().getSingleCartItem().name).isEqualTo("French Product Name")
    }

    @Test
    fun `minimum is selected according to first order or not`() {
        val brand = testSetupHelper.createBrand(
            firstOrderMinimumAmountCents = 100_00L,
            reorderMinimumAmountCents = 50_00L,
        )
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(product.token)

        val retailerUser = retailerUserTesterFactory.create()

        retailerUser.addToCart(product, productOption, 6)

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(minimumOrderAmount).isEqualTo(moneyOf(100_00L, USD))
            assertThat(amountBelowMinimum).isEqualTo(moneyOf(40_00L, USD))
        }

        clock.advance(1, MINUTES) // Bust RetailerOrderedBrandsCache
        testSetupHelper.createBrandOrder(retailerUser.retailerToken, brand.token)
        testSetupHelper.updateRetailer(retailerUser.retailerToken) { event ->
            event.copy(lastOrderAt = clock.currentDateTime())
        }

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(minimumOrderAmount).isEqualTo(moneyOf(50_00L, USD))
            assertThat(amountBelowMinimum).isEqualTo(moneyOf(-10_00L, USD))
        }
    }

    @Test
    fun `below minimum properly populated`() {
        val brand1 = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 100_00L)
        val brand2 = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 50_00L)

        val product1 = testSetupHelper.publishProduct(brandToken = brand1.token)
        val productOption1 = testSetupHelper.createProductOption(product1.token)

        val product2 = testSetupHelper.publishProduct(brandToken = brand2.token)
        val productOption2 = testSetupHelper.createProductOption(product2.token)

        val retailerUser = retailerUserTesterFactory.create()

        retailerUser.addToCart(product1, productOption1, 6)
        retailerUser.addToCart(product2, productOption2, 6)

        val response = retailerUser.getCart().brandCarts
        with(response) {
            assertThat(single { it.brandToken == brand1.token.id }.state).isEqualTo(BELOW_MINIMUM)
            assertThat(single { it.brandToken == brand2.token.id }.state).isEqualTo(READY_FOR_CHECKOUT)
        }

        val response2 = retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    cartItemForUpdate(product1, productOption1, amount = 11),
                    cartItemForUpdate(product2, productOption2, amount = 3),
                ),
            ),
        )

        with(response2.brandCarts) {
            assertThat(single { it.brandToken == brand1.token.id }.state).isEqualTo(READY_FOR_CHECKOUT)
            assertThat(single { it.brandToken == brand2.token.id }.state).isEqualTo(BELOW_MINIMUM)
        }
    }

    @Test
    fun `USD brand minimums for non-US countries shouldn't be used as fallback`() {
        val brand = testSetupHelper.createBrand(
            minimums = listOf(
                Brand.Minimum(
                    country = "USA",
                    retailerRegion = USA_RETAILER_REGION,
                    firstOrderMinimum = moneyOf(50_00, USD),
                    reorderMinimum = moneyOf(50_00, USD),
                ),
                Brand.Minimum(
                    country = "CHE",
                    retailerRegion = CHE_RETAILER_REGION,
                    firstOrderMinimum = moneyOf(60_00, USD),
                    reorderMinimum = moneyOf(60_00, USD),
                ),
                Brand.Minimum(
                    country = "NOR",
                    retailerRegion = NOR_RETAILER_REGION,
                    firstOrderMinimum = moneyOf(70_00, USD),
                    reorderMinimum = moneyOf(70_00, USD),
                ),
            ),
        )

        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(product.token)

        val retailerUser = retailerUserTesterFactory.create(country = CAN, currency = USD)

        retailerUser.addToCart(product, productOption, 1)

        val response = retailerUser.getCart().brandCarts.single { it.brandToken == brand.token.id }
        with(response) {
            assertThat(state).isEqualTo(BELOW_MINIMUM)
            assertThat(minimumOrderAmount).isEqualToUSD(50_00L)
        }
    }

    @Test
    fun `brand cart contains estimatedShipDateFormatted and estimatedGetByDateFormatted`() {
        clock.setNow(DateTime(2020, 3, 1, 0, 0, 0))

        val brand1 = testSetupHelper.createBrand(
            leadTimeDays = 10L,
            shipsFromAddress = USA_ADDRESS.copy(token = Token.generate<ADDRESS>().id),
        )
        val brand2 = testSetupHelper.createBrand(lowerBoundLeadTimeDays = 5L)
        val brand3 = testSetupHelper.createBrand(
            lowerBoundLeadTimeDays = 6L,
            upperBoundLeadTimeDays = 8L,
            shipsFromAddress = USA_ADDRESS.copy(token = Token.generate<ADDRESS>().id),
        )
        val brand4 = testSetupHelper.createBrand(
            leadTimeDays = 20L,
            lowerBoundLeadTimeDays = 10L,
            upperBoundLeadTimeDays = 15L,
            shipsFromAddress = USA_ADDRESS.copy(token = Token.generate<ADDRESS>().id),
        )
        val brand5 = testSetupHelper.createBrand(
            leadTimeDays = 0L,
            lowerBoundLeadTimeDays = 0L,
            upperBoundLeadTimeDays = 0L,
        )

        val retailerUser = retailerUserTesterFactory.create()

        for (brand in setOf(brand1, brand2, brand3, brand4, brand5)) {
            val product = testSetupHelper.publishProduct(brandToken = brand.token)
            val productOption = testSetupHelper.createProductOption(product.token)
            retailerUser.addToCart(product, productOption, 6)
        }

        retailerUser.updateCart(
            UpdateCartRequestV2(
                requestedShipDates = mapOf(
                    brand2.token.id to clock.currentDateTime().plusDays(17).millis,
                    brand3.token.id to clock.currentDateTime().plusDays(20).millis,
                ),
            ),
        )
        val brandCartsAfterUpdate = retailerUser.getCart().brandCarts

        // RetailerUserTester seeds FakeShipToAddressClient with USA_ADDRESS for the retailer's
        // default shipping address. Brand1/Brand4 also ship from USA_ADDRESS, so the shipping-time
        // estimator computes USPS Zone 1 (1-2 days) instead of the default (0-7 days) used when
        // bestLocation is null. Brand2 (requested ship date) and Brand5 (no shipsFromAddress)
        // are unaffected.
        with(brandCartsAfterUpdate) {
            assertThat(single { it.brandToken == brand1.token.id }.estimatedGetByDateRangeFormatted)
                .isEqualTo("Est. delivery <u>Mar 15</u>")
            assertThat(single { it.brandToken == brand1.token.id }.estimatedShipDateFormatted)
                .isEqualTo("Est. delivery Mar 15")
            assertThat(single { it.brandToken == brand2.token.id }.estimatedGetByDateRangeFormatted)
                .isEqualTo("Est. delivery <u>Mar 18, 2020</u>")
            assertThat(single { it.brandToken == brand2.token.id }.estimatedShipDateFormatted)
                .isEqualTo("Est. delivery Mar 18, 2020") // Updated with requested ship date
            assertThat(single { it.brandToken == brand3.token.id }.estimatedGetByDateRangeFormatted)
                .isEqualTo("Est. delivery <u>Mar 21, 2020</u>")
            assertThat(single { it.brandToken == brand3.token.id }.estimatedShipDateFormatted)
                .isEqualTo("Est. delivery Mar 21, 2020") // Updated with requested ship date
            assertThat(single { it.brandToken == brand4.token.id }.estimatedGetByDateRangeFormatted)
                .isEqualTo("Est. delivery <u>Mar 14-22</u>")
            assertThat(single { it.brandToken == brand4.token.id }.estimatedShipDateFormatted)
                .isEqualTo("Est. delivery Mar 14-22")
            assertThat(single { it.brandToken == brand5.token.id }.estimatedGetByDateRangeFormatted)
                .isEqualTo("Est. delivery <u>Mar 2-9</u>")
            assertThat(single { it.brandToken == brand5.token.id }.estimatedShipDateFormatted)
                .isEqualTo("Est. delivery Mar 2-9")
        }

        with(retailerUser.getCart().brandCarts) {
            assertThat(single { it.brandToken == brand1.token.id }.estimatedGetByDateRangeFormatted)
                .isEqualTo("Est. delivery <u>Mar 15</u>")
            assertThat(single { it.brandToken == brand1.token.id }.estimatedShipDateFormatted)
                .isEqualTo("Est. delivery Mar 15")
            assertThat(single { it.brandToken == brand2.token.id }.estimatedGetByDateRangeFormatted)
                .isEqualTo("Est. delivery <u>Mar 18, 2020</u>")
            assertThat(single { it.brandToken == brand2.token.id }.estimatedShipDateFormatted)
                .isEqualTo("Est. delivery Mar 18, 2020") // Updated with requested ship date
            assertThat(single { it.brandToken == brand3.token.id }.estimatedGetByDateRangeFormatted)
                .isEqualTo("Est. delivery <u>Mar 21, 2020</u>")
            assertThat(single { it.brandToken == brand3.token.id }.estimatedShipDateFormatted)
                .isEqualTo("Est. delivery Mar 21, 2020") // Updated with requested ship date
            assertThat(single { it.brandToken == brand4.token.id }.estimatedGetByDateRangeFormatted)
                .isEqualTo("Est. delivery <u>Mar 14-22</u>")
            assertThat(single { it.brandToken == brand4.token.id }.estimatedShipDateFormatted)
                .isEqualTo("Est. delivery Mar 14-22")
            assertThat(single { it.brandToken == brand5.token.id }.estimatedGetByDateRangeFormatted)
                .isEqualTo("Est. delivery <u>Mar 2-9</u>")
            assertThat(single { it.brandToken == brand5.token.id }.estimatedShipDateFormatted)
                .isEqualTo("Est. delivery Mar 2-9")
        }

        eventBus.simulatePublish(
            GlobalHolidayEvent(
                version = 0,
                country = USA,
                date = DateTime(2020, 3, 10, 0, 0, 0),
                holidayName = "A great holiday",
            ),
        )

        cacheInvalidator.invalidateCacheWithUniquePrefix("BusinessDaysCalculator.holidaysInYearForCountryCache")

        with(retailerUser.getCart().brandCarts) {
            // After Mar 10 holiday, brand1's lead time shifts +1 BD (Mar 13 -> Mar 16). Plus Zone 1
            // upper (2) = Mar 18. Brand4's lead window shifts (Mar 13, Mar 20) -> (Mar 16, Mar 23);
            // plus Zone 1 (1, 2) = (Mar 17, Mar 25). Brand5 has no shipsFromAddress so still uses
            // the default (0, 7) shipping window.
            assertThat(single { it.brandToken == brand1.token.id }.estimatedGetByDateRangeFormatted)
                .isEqualTo("Est. delivery <u>Mar 18</u>")
            assertThat(single { it.brandToken == brand1.token.id }.estimatedShipDateFormatted)
                .isEqualTo("Est. delivery Mar 18")
            assertThat(single { it.brandToken == brand2.token.id }.estimatedGetByDateRangeFormatted)
                .isEqualTo("Est. delivery <u>Mar 18, 2020</u>")
            assertThat(single { it.brandToken == brand2.token.id }.estimatedShipDateFormatted)
                .isEqualTo("Est. delivery Mar 18, 2020") // Updated with requested ship date
            assertThat(single { it.brandToken == brand3.token.id }.estimatedGetByDateRangeFormatted)
                .isEqualTo("Est. delivery <u>Mar 21, 2020</u>")
            assertThat(single { it.brandToken == brand3.token.id }.estimatedShipDateFormatted)
                .isEqualTo("Est. delivery Mar 21, 2020") // Updated with requested ship date
            assertThat(single { it.brandToken == brand4.token.id }.estimatedGetByDateRangeFormatted)
                .isEqualTo("Est. delivery <u>Mar 17-25</u>")
            assertThat(single { it.brandToken == brand4.token.id }.estimatedShipDateFormatted)
                .isEqualTo("Est. delivery Mar 17-25")
            assertThat(single { it.brandToken == brand5.token.id }.estimatedGetByDateRangeFormatted)
                .isEqualTo("Est. delivery <u>Mar 2-9</u>")
            assertThat(single { it.brandToken == brand5.token.id }.estimatedShipDateFormatted)
                .isEqualTo("Est. delivery Mar 2-9")
        }
    }

    @Test
    fun `non-returnable reason data is populated`() {
        val brand = testSetupHelper.createBrand()
        val faceMaskProduct = testSetupHelper.publishProduct(brandToken = brand.token, nonReturnableReason = FACE_MASK)
        val faceMaskProductOption = testSetupHelper.createProductOption(faceMaskProduct.token)

        val otherProduct = testSetupHelper.publishProduct(brandToken = brand.token)
        val otherProductOption = testSetupHelper.createProductOption(otherProduct.token)

        val retailerUser = retailerUserTesterFactory.create()

        retailerUser.addToCart(faceMaskProduct, faceMaskProductOption)
        retailerUser.addToCart(otherProduct, otherProductOption)

        val cartItems = retailerUser.getCart().brandCarts.single().cartItems.values
        with(cartItems.single { it.productOptionToken == faceMaskProductOption.token.id }.nonReturnableReasonData!!) {
            assertThat(shortMessage).isEqualTo("This item is not returnable")
            assertThat(nonReturnableReason).isEqualTo(FACE_MASK)
        }

        assertThat(cartItems.single { it.productOptionToken == otherProductOption.token.id }.nonReturnableReasonData)
            .isNull()
    }

    @Test
    fun `product badges Faire Bestseller badge is returned to user`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(product.token)
        badgeTestUtils.putBadgesInDynamoDb(mapOf(product.token to listOf(FAIRE_BESTSELLER)))
        val retailerUser = retailerUserTesterFactory.create()
        retailerUser.addToCart(product, productOption)

        assertThat(
            retailerUser.getCart().getSingleCartItem().badgeList!!.badges,
        ).anyMatch { it.displayToUser != false && it.type == FAIRE_BESTSELLER }
    }

    @Test
    fun `product badges that should not be displayed to user are filtered out`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(product.token)

        // PREVIOUSLY_ORDERED badge type should not show up in cart service. It is not dynamo-driven, but we are using the
        // badge type here for testing purposes only because the other types caused errors.
        badgeFetcher.setBadges(mapOf(product.token to listOf(PREVIOUSLY_ORDERED)))
        val retailerUser = retailerUserTesterFactory.create()
        retailerUser.addToCart(product, productOption)

        assertThat(retailerUser.getCart().getSingleCartItem().badgeList?.badges ?: listOf()).isEmpty()
    }

    @Test
    @RunJobs
    fun `Additional brand details are returned in brandCart and hasOrderedFromBrand populates from cache`() {
        val vacationStart = clock.currentDateTime().plusDays(5)
        val vacationEnd = clock.currentDateTime().plusDays(6)

        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get()
            .setLowerBoundsLeadTimeDays(10)
            .setUpperBoundsLeadTimeDays(11)
            .setLeadTimeDays(5)
            .setVacationStartDate(vacationStart)
            .setVacationEndDate(vacationEnd)
            .setAllowsScheduledOrders(true)
            .build()
        val product = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(10L)
            .build(brand)
        val productOption = product.options.first()

        retailerUserTester.updateCart(
            listOf(
                CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = 30L,
                ),
            ),
        )

        with(retailerUserTester.getCart(brandTokens = listOf(brand.token)).brandCarts.single()) {
            assertThat(lowerBoundLeadTimeDays).isEqualTo(10)
            assertThat(upperBoundLeadTimeDays).isEqualTo(11)
            assertThat(leadTimeDays).isEqualTo(5)
            assertThat(vacationStartDate).isEqualTo(vacationStart.millis)
            assertThat(vacationEndDate).isEqualTo(vacationEnd.millis)
            assertThat(allowsScheduledOrders).isTrue()
            assertThat(hasOrderedFromBrand).isFalse()
            assertThat(savedForLater).isFalse()
        }

        retailerUserTester.checkoutCart(listOf(brand.token))
        retailerUserTester.updateCart(
            listOf(
                CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = 30L,
                ),
            ),
        )

        assertThat(retailerUserTester.getCart(brandTokens = listOf(brand.token)).brandCarts.single().hasOrderedFromBrand)
            .isTrue()
    }

    @Test
    fun `sorting brand carts`() {
        val brand1 = brandBuilderProvider.get().build()
        val product1 = productBuilderProvider.get().setUnitMultiplier(1).build(brand1)

        val brand2 = brandBuilderProvider.get().build()
        val product2 = productBuilderProvider.get().setUnitMultiplier(1).build(brand2)
        val product3 = productBuilderProvider.get().setUnitMultiplier(1).build(brand2)

        val retailerUser = retailerUserTesterFactory.create()

        retailerUser.updateCart(
            listOf(
                CartItemForUpdate(
                    productOptionToken = product1.options.first().token.id,
                    quantity = 10L,
                ),
            ),
        )
        clock.advance(1, TimeUnit.SECONDS)
        retailerUser.updateCart(
            listOf(
                CartItemForUpdate(
                    productOptionToken = product2.options.first().token.id,
                    quantity = 10L,
                ),
            ),
        )
        clock.advance(1, TimeUnit.SECONDS)

        with(retailerUser.getCart(sortBrandCartsBy = BrandCartsSortBy.UPDATED_AT)) {
            assertThat(brandCarts.first().brandToken).isEqualTo(brand2.token.id)
            assertThat(brandCarts.last().brandToken).isEqualTo(brand1.token.id)
        }

        // Update quantity of brand1 cart item
        retailerUser.updateCart(
            listOf(
                CartItemForUpdate(
                    productOptionToken = product1.options.first().token.id,
                    quantity = 20L,
                ),
            ),
        )
        clock.advance(1, TimeUnit.SECONDS)

        with(retailerUser.getCart(sortBrandCartsBy = BrandCartsSortBy.UPDATED_AT)) {
            assertThat(brandCarts.first().brandToken).isEqualTo(brand1.token.id)
            assertThat(brandCarts.last().brandToken).isEqualTo(brand2.token.id)
        }

        // Add product from brand2
        retailerUser.updateCart(
            listOf(
                CartItemForUpdate(
                    productOptionToken = product3.options.first().token.id,
                    quantity = 10L,
                ),
            ),
        )
        clock.advance(1, TimeUnit.SECONDS)

        val cartResponse = retailerUser.getCart(sortBrandCartsBy = BrandCartsSortBy.UPDATED_AT)
        with(cartResponse) {
            assertThat(brandCarts.first().brandToken).isEqualTo(brand2.token.id)
            assertThat(brandCarts.last().brandToken).isEqualTo(brand1.token.id)
        }

        // Move brand1 to and from saved for later at brand-cart level
        retailerUser.updateBrandCartSavedForLater(brand1.token, savedForLater = true)

        clock.advance(1, TimeUnit.SECONDS)
        retailerUser.updateBrandCartSavedForLater(brand1.token, savedForLater = false)
        clock.advance(1, TimeUnit.SECONDS)

        with(retailerUser.getCart(sortBrandCartsBy = BrandCartsSortBy.UPDATED_AT)) {
            assertThat(brandCarts.first().brandToken).isEqualTo(brand1.token.id)
            assertThat(brandCarts.last().brandToken).isEqualTo(brand2.token.id)
        }
    }

    @Test
    fun `cart item total correctly converts based on currency override`() {
        val brand1 = brandBuilderProvider.get().build()
        val product1 = productBuilderProvider.get()
            .setPricesByWholesale(750L)
            .setUnitMultiplier(1)
            .build(brand1)

        conversionRateRetriever.configureRate(USD, CAD, 0.9020065043)
        conversionRateRetriever.configureRate(CAD, USD, 1.0 / 0.9020065043)

        val retailerUser = retailerUserTesterFactory.create()

        val cartToken = retailerUser.cartToken
        retailerUser.updateCart(
            listOf(
                CartItemForUpdate(
                    productOptionToken = product1.options.first().token.id,
                    quantity = 20L,
                ),
            ),
        )

        with(retailerUser.getCart(cartToken).getSingleCartItem()) {
            assertThat(price).isEqualTo(moneyOf(7_50L, USD))
            assertThat(totalPrice).isEqualTo(moneyOf(150_00L, USD))
        }

        actionScopedRequestInformationProvider.withRequestInformationOverride(
            headers = mapOf(ACCEPT_CURRENCY_HEADER_NAME to "CAD"),
        ) {
            with(retailerUser.getCart(cartToken).getSingleCartItem()) {
                assertThat(price).isEqualTo(moneyOf(6_77L, CAD).withOriginalAmount(moneyOf(7_50L, USD)))
                assertThat(totalPrice).isEqualTo(moneyOf(135_40, CAD))
            }
        }
    }

    @Test
    fun `a users language overrides the Accept-Language header`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            name = "Candle",
            translatedNames = mapOf(FRENCH to "fr:Candle"),
        )
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val retailerUserTester = retailerUserTesterFactory.create(localeKey = FRENCH)

        val frenchCartResponse = retailerUserTester.addToCart(product, productOption)
        assertThat(frenchCartResponse.getSingleCartItem().name).isEqualTo("fr:Candle")
        actionScopedRequestInformationProvider.withRequestInformationOverride(
            headers = mapOf(HttpHeaders.ACCEPT_LANGUAGE to "en, fr;q=0.9, en;q=0.8, de;q=0.7, *;q=0.5"),
        ) {
            val englishResponse = retailerUserTester.getCart()
            assertThat(englishResponse.getSingleCartItem().name).isEqualTo("fr:Candle")
        }

        actionScopedRequestInformationProvider.withRequestInformationOverride(
            headers = mapOf(HttpHeaders.ACCEPT_LANGUAGE to "*"),
        ) {
            val anyLanguageResponse = retailerUserTester.getCart()
            assertThat(anyLanguageResponse.getSingleCartItem().name).isEqualTo("fr:Candle")
        }
    }

    @Test
    fun `cartBrands active in top shop program should have isTopShop as true`() {
        val topShopBrand = testSetupHelper.createBrand(isCurrentlyTopShop = true)
        val topShopProduct = testSetupHelper.publishProduct(brandToken = topShopBrand.token)
        val topShopProductOption = testSetupHelper.createProductOption(productToken = topShopProduct.token)
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)

        val retailerUserTester = retailerUserTesterFactory.create()
        retailerUserTester.addToCart(topShopProduct, topShopProductOption)
        retailerUserTester.addToCart(product, productOption)

        with(retailerUserTester.getCart()) {
            assertThat(brandCarts.single { it.brandToken == brand.token.id }.isTopShop).isNull()
            assertThat((brandCarts.single { it.brandToken == topShopBrand.token.id }).isTopShop).isTrue()
        }
    }

    @Test
    @RunJobs
    fun `check BrandCart has basedIn`() {
        val brand = testSetupHelper.createBrand(basedInCountry = GBR)
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val retailerUserTester = retailerUserTesterFactory.create()

        retailerUserTester.addToCart(product, productOption)
        assertThat(retailerUserTester.getCart().brandCarts.single().basedIn).isEqualTo("GBR")
    }

    @Test
    fun `cart items are sorted based on addedToCartAt`() {
        val brand = testSetupHelper.createBrand(basedInCountry = GBR)
        val retailerUserTester = retailerUserTesterFactory.create()

        val product1 = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption1 = testSetupHelper.createProductOption(productToken = product1.token)
        val product2 = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption2 = testSetupHelper.createProductOption(productToken = product2.token)
        val product3 = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption3 = testSetupHelper.createProductOption(productToken = product3.token)

        // Products are added to cart 1 minute apart
        retailerUserTester.addToCart(product3, productOption3)
        clock.advance(1, MINUTES)

        retailerUserTester.addToCart(product2, productOption2)
        clock.advance(1, MINUTES)

        retailerUserTester.addToCart(product1, productOption1)
        clock.advance(1, MINUTES)

        // Product1 was added most recently, so it's at the top of the list
        var cartItemsResponse = retailerUserTester.getCart().getAllCartItems()
        assertThat(cartItemsResponse)
            .extracting<Token<PRODUCT_OPTION>> { it.productOptionToken!!.toToken() }
            .containsExactly(productOption1.token, productOption2.token, productOption3.token)
        clock.advance(1, MINUTES)

        val cartItemToken1 = cartItemsResponse.single { it.productToken!!.toToken<PRODUCT>() == product1.token }
            .token!!.toToken<CART_ITEM>()
        val cartItemToken2 = cartItemsResponse.single { it.productToken!!.toToken<PRODUCT>() == product2.token }
            .token!!.toToken<CART_ITEM>()
        val cartItemToken3 = cartItemsResponse.single { it.productToken!!.toToken<PRODUCT>() == product3.token }
            .token!!.toToken<CART_ITEM>()

        // Remove Product2 from cart
        cartItemsResponse = retailerUserTester.removeFromCart(cartItemToken2).getAllCartItems()
        assertThat(cartItemsResponse)
            .extracting<Token<PRODUCT_OPTION>> { it.productOptionToken!!.toToken() }
            .containsExactly(productOption1.token, productOption3.token)
        clock.advance(1, MINUTES)

        // Add it back and it will appear at the top of the list
        cartItemsResponse = retailerUserTester.addToCart(product2, productOption2).getAllCartItems()
        assertThat(cartItemsResponse)
            .extracting<Token<PRODUCT_OPTION>> { it.productOptionToken!!.toToken() }
            .containsExactly(productOption2.token, productOption1.token, productOption3.token)
        clock.advance(1, MINUTES)

        // Still has the same cart token
        val newCartItemToken2 = cartItemsResponse.single { it.productToken!!.toToken<PRODUCT>() == product2.token }
            .token!!.toToken<CART_ITEM>()

        assertThat(newCartItemToken2).isEqualTo(cartItemToken2)

        val cartItem1 = retailerUserTester.getCart().getAllCartItems()
            .single { it.token!!.toToken<CART_ITEM>() == cartItemToken1 }

        // Updating the quantity of an item in cart doesn't move it around
        cartItemsResponse = retailerUserTester.updateCart(
            cartItem = cartItem1.copy(quantity = 50L),
        ).getAllCartItems()

        assertThat(cartItemsResponse)
            .extracting<Token<PRODUCT_OPTION>> { it.productOptionToken!!.toToken() }
            .containsExactly(productOption2.token, productOption1.token, productOption3.token)
        clock.advance(1, MINUTES)

        // Remove it entire and re-add it
        cartItemsResponse = retailerUserTester.removeFromCart(cartItemToken3).getAllCartItems()
        assertThat(cartItemsResponse)
            .extracting<Token<PRODUCT_OPTION>> { it.productOptionToken!!.toToken() }
            .containsExactly(productOption2.token, productOption1.token)
        clock.advance(1, MINUTES)

        cartItemsResponse = retailerUserTester.addToCart(product3, productOption3).getAllCartItems()
        assertThat(cartItemsResponse)
            .extracting<Token<PRODUCT_OPTION>> { it.productOptionToken!!.toToken() }
            .containsExactly(productOption3.token, productOption2.token, productOption1.token)
    }

    private fun cartItemForUpdate(
        product: ProductEvent,
        productOption: ProductOptionEvent,
        amount: Int = 1,
        savedForLater: Boolean = false,
    ): CartItemForUpdate {
        return CartItemForUpdate(
            productOptionToken = productOption.token.id,
            quantity = amount * product.unitMultiplier,
            savedForLater = savedForLater,
        )
    }
}
