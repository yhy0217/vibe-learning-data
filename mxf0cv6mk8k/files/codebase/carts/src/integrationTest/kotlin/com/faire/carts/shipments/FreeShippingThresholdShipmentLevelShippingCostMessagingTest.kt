package com.faire.carts.shipments

import com.faire.address.AddressFixtures
import com.faire.address.Country
import com.faire.brand.NewArrivalsBrandFetcher.Companion.FD_INCENTIVE_REWARD_DURATION
import com.faire.brand.NewArrivalsBrandFetcher.Companion.FEATURED_NEW_ARRIVALS_DURATION
import com.faire.brands.BrandEvent
import com.faire.carts.CartSetting.MOBILE_FS_CART_BRAND_LEVEL_INTERACTIONS_260722
import com.faire.carts.CoreCartSetting.ENABLE_ONE_SHIPMENT_PER_SHIP_DATE_RETAILER_261103
import com.faire.carts.MembershipTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.localization.MoneyFormatter
import com.faire.localization.MoneyFormatter.ShowCents.NONZERO
import com.faire.proto.brand.featured_new_arrivals.FaireDirectAdoptionExperience.Experience.ELIGIBLE_FOR_INCENTIVE
import com.faire.proto.carts.CartItemV2
import com.faire.proto.carts.ShipmentGroup
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING_WITH_THRESHOLD
import com.faire.proto.data.BrandShippingZone.GeographyShippingZone.ShippingRegion
import com.faire.proto.data.BrandShippingZone.ShippingRateCard
import com.faire.proto.data.BrandShippingZone.ShippingRateCard.ShippingRateTier
import com.faire.proto.data.BrandShippingZone.ShippingRateCard.WeightCondition
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.InformationMessage.Type.GUARANTEED_FREE_SHIPPING_THRESHOLD
import com.faire.proto.data.Membership
import com.faire.proto.data.ProductOption
import com.faire.proto.data.StateOrProvince.USA_CA
import com.faire.proto.measurements.MassUnit.POUNDS
import com.faire.retailers.insider.MembershipEligibility
import com.faire.settings.SettingsMutator
import com.faire.shipments.BrandShippingZoneEvent
import com.faire.shipments.CoreShipmentSetting.FREE_SHIPPING_THRESHOLDS_ICON_URL
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.USD
import org.joda.time.Duration
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class FreeShippingThresholdShipmentLevelShippingCostMessagingTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var moneyFormatter: MoneyFormatter

    @Inject
    private lateinit var membershipUtils: MembershipTestUtils

    @Inject
    private lateinit var clock: TestClock

    private lateinit var retailerUserTester: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent
    private lateinit var preorderProduct: ProductEvent
    private lateinit var preorderProductWithPastShippingWindow: ProductEvent
    private lateinit var productOption: ProductOptionEvent
    private lateinit var preorderProductOption: ProductOptionEvent
    private lateinit var preorderProductOptionWithPastShippingWindow: ProductOptionEvent
    private lateinit var shippingRateCard: ShippingRateCard
    private lateinit var shippingRegions: List<ShippingRegion>

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(MOBILE_FS_CART_BRAND_LEVEL_INTERACTIONS_260722, false)
        settingsMutator.writeSingleValue(
            setting = FREE_SHIPPING_THRESHOLDS_ICON_URL,
            value = "https://cdn.faire.com/fastly/free-shipping-thresholds-icon.png",
        )
        retailerUserTester = retailerUserTesterFactory.create()
        retailerUserTester.setRetailerAddress(AddressFixtures.USA_ADDRESS)
        brand = testSetupHelper.createBrand()
        product = testSetupHelper.publishProduct(brandToken = brand.token)
        preorderProduct = testSetupHelper.publishProduct(
            brandToken = brand.token,
            preorderable = true,
            expectedShipDate = clock.currentDateTime().plusDays(1),
            expectedShipWindowDays = 7,
        )
        preorderProductWithPastShippingWindow = testSetupHelper.publishProduct(
            brandToken = brand.token,
            preorderable = true,
            expectedShipDate = clock.currentDateTime().minusDays(10),
            expectedShipWindowDays = 7,
        )
        productOption = testSetupHelper.createProductOption(productToken = product.token)
        preorderProductOption = testSetupHelper.createProductOption(
            productToken = preorderProduct.token,
            orderabilityType = ProductOption.OrderabilityType.PREORDER,
            expectedShipDate = clock.currentDateTime().plusDays(1),
            expectedShipWindowDays = 7,
        )
        preorderProductOptionWithPastShippingWindow = testSetupHelper.createProductOption(
            productToken = preorderProductWithPastShippingWindow.token,
            orderabilityType = ProductOption.OrderabilityType.PREORDER,
            expectedShipDate = clock.currentDateTime().minusDays(10),
            expectedShipWindowDays = 7,
        )

        // Shipping regions are first created in ShippingProfileService and always exist/are created before a shipping zone
        shippingRegions = listOf(
            ShippingRegion(
                country = Country.USA.iso3166alpha3,
                stateOrProvince = USA_CA,
            ),
            ShippingRegion(
                country = Country.LUX.iso3166alpha3,
            ),
        )
        for (shippingRegion in shippingRegions) {
            testSetupHelper.createShippingRegion(
                country = Country.fromIsoCode(shippingRegion.country!!)!!,
                stateOrProvince = shippingRegion.stateOrProvince,
            )
        }

        shippingRateCard = ShippingRateCard(
            cardPricingType = ShippingRateCard.CardPricingType.FLAT_RATE_RULES,
            shippingRateTiers = listOf(
                ShippingRateTier(
                    pricingInfo = ShippingRateCard.PricingInfo(
                        pricingType = ShippingRateCard.RateTierPricingType.FLAT_RATE_TIER,
                        flatRatePricing = moneyOf(50_00L, USD),
                    ),
                    weightCondition = WeightCondition(minValue = 0f, massUnit = POUNDS),
                ),
            ),
        )

        membershipUtils.configureAllMembershipBuckets()
    }

    @Test
    fun `free shipping threshold messaging is shown when below threshold`() {
        createFreeShippingThresholdForBrand(
            brandToken = brand.token,
            shippingRegions = shippingRegions,
            freeShippingThreshold = moneyOf(100_00L, CurrencyUnit.USD),
        )

        // $90 < $100
        val cartItems = listOf(
            CartItemV2(
                productOptionToken = preorderProductOption.token.id,
                quantity = 9L,
            ),
            CartItemV2(
                productOptionToken = productOption.token.id,
                quantity = 9L,
            ),
        )

        retailerUserTester.updateCart(cartItems)
        with(retailerUserTester.getCart().brandCarts.single()) {
            assertFreeShippingThresholdInformationMessage(
                shipmentGroup = shipmentGroups.first(),
                expectedGmvUntilFreeShipping = moneyOf(10_00L, CurrencyUnit.USD),
                isAboveFreeShippingThreshold = false,
            )
            assertFreeShippingThresholdInformationMessage(
                shipmentGroup = shipmentGroups.last(),
                expectedGmvUntilFreeShipping = moneyOf(10_00L, CurrencyUnit.USD),
                isAboveFreeShippingThreshold = false,
            )
        }
    }

    @Test
    fun `free shipping threshold messaging is shown for scheduled order`() {
        createFreeShippingThresholdForBrand(
            brandToken = brand.token,
            shippingRegions = shippingRegions,
            freeShippingThreshold = moneyOf(100_00L, CurrencyUnit.USD),
        )

        // update requested ship date for scheduled order
        retailerUserTester.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = preorderProductOption.token.id,
                        quantity = 9L,
                    ),
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = productOption.token.id,
                        quantity = 8L,
                    ),
                ),
                requestedShipDates = mapOf(brand.token.id to clock.currentDateTime().plusDays(30).millis),
            ),
        )

        with(retailerUserTester.getCart().brandCarts.single()) {
            assertThat(shipmentGroups.first().title).isEqualTo("Ships January 31, 2016")
            assertThat(shipmentGroups.last().title).isEqualTo("Ships January 2, 2016")
            assertFreeShippingThresholdInformationMessage(
                shipmentGroup = shipmentGroups.first(),
                expectedGmvUntilFreeShipping = moneyOf(20_00L, CurrencyUnit.USD),
                isAboveFreeShippingThreshold = false,
            )
            assertFreeShippingThresholdInformationMessage(
                shipmentGroup = shipmentGroups.last(),
                expectedGmvUntilFreeShipping = moneyOf(10_00L, CurrencyUnit.USD),
                isAboveFreeShippingThreshold = false,
            )
        }
    }

    @Test
    fun `above free shipping threshold messaging is shown when above threshold`() {
        createFreeShippingThresholdForBrand(
            brandToken = brand.token,
            shippingRegions = shippingRegions,
            freeShippingThreshold = moneyOf(100_00L, CurrencyUnit.USD),
        )

        // $100 >= $100, $130 > $100
        val cartItems = listOf(
            CartItemV2(
                productOptionToken = preorderProductOption.token.id,
                quantity = 10L,
            ),
            CartItemV2(
                productOptionToken = productOption.token.id,
                quantity = 13L,
            ),
        )

        retailerUserTester.updateCart(cartItems)
        with(retailerUserTester.getCart().brandCarts.single()) {
            assertFreeShippingThresholdInformationMessage(
                shipmentGroup = shipmentGroups.first(),
                expectedGmvUntilFreeShipping = moneyOf(0L, CurrencyUnit.USD),
                isAboveFreeShippingThreshold = true,
            )
            assertFreeShippingThresholdInformationMessage(
                shipmentGroup = shipmentGroups.last(),
                expectedGmvUntilFreeShipping = moneyOf(0L, CurrencyUnit.USD),
                isAboveFreeShippingThreshold = true,
            )
        }
    }

    @Test
    fun `free shipping threshold messaging is not shown if not meet minimum order amount`() {
        createFreeShippingThresholdForBrand(
            brandToken = brand.token,
            shippingRegions = shippingRegions,
            freeShippingThreshold = moneyOf(100_00L, CurrencyUnit.USD),
        )

        // $90 < $100
        val cartItems = listOf(
            CartItemV2(
                productOptionToken = preorderProductOption.token.id,
                quantity = 3L,
            ),
            CartItemV2(
                productOptionToken = productOption.token.id,
                quantity = 5L,
            ),
        )

        retailerUserTester.updateCart(cartItems)
        assertFreeShippingThresholdInformationMessageIsNull(retailerUserTester)
    }

    @Test
    fun `above free shipping threshold messaging is shown when above threshold if not meet minimum order amount`() {
        createFreeShippingThresholdForBrand(
            brandToken = brand.token,
            shippingRegions = shippingRegions,
            freeShippingThreshold = moneyOf(40_00L, CurrencyUnit.USD),
        )

        // $100 >= $100, $130 > $100
        val cartItems = listOf(
            CartItemV2(
                productOptionToken = preorderProductOption.token.id,
                quantity = 4L,
            ),
            CartItemV2(
                productOptionToken = productOption.token.id,
                quantity = 5L,
            ),
        )

        retailerUserTester.updateCart(cartItems)
        assertFreeShippingThresholdInformationMessageIsNull(retailerUserTester)
    }

    @Test
    fun `correct free shipping threshold messaging is shown at shipment group level`() {
        createFreeShippingThresholdForBrand(
            brandToken = brand.token,
            shippingRegions = shippingRegions,
            freeShippingThreshold = moneyOf(120_00L, CurrencyUnit.USD),
        )

        // $100 >= $100, $130 > $100
        val cartItems = listOf(
            CartItemV2(
                productOptionToken = productOption.token.id,
                quantity = 10L,
            ),
        )

        retailerUserTester.updateCart(cartItems)
        with(retailerUserTester.getCart().brandCarts.single()) {
            assertFreeShippingThresholdInformationMessage(
                shipmentGroup = shipmentGroups.first(),
                expectedGmvUntilFreeShipping = moneyOf(20_00L, CurrencyUnit.USD),
                isAboveFreeShippingThreshold = false,
            )
        }
    }

    @Test
    fun `correct free shipping threshold messaging is shown at shipment group level for mix of shipping dates`() {
        createFreeShippingThresholdForBrand(
            brandToken = brand.token,
            shippingRegions = shippingRegions,
            freeShippingThreshold = moneyOf(100_00L, CurrencyUnit.USD),
        )
        val anotherPreorderProduct = testSetupHelper.publishProduct(
            brandToken = brand.token,
            preorderable = true,
            expectedShipDate = clock.currentDateTime(),
            expectedShipWindowDays = 7,
        )
        val anotherPreorderProductOption = testSetupHelper.createProductOption(
            productToken = anotherPreorderProduct.token,
            orderabilityType = ProductOption.OrderabilityType.PREORDER,
            expectedShipDate = clock.currentDateTime().plusDays(1),
            expectedShipWindowDays = 7,
        )

        // $80 < $100, $80 + $20 > $100
        val cartItems = listOf(
            CartItemV2(
                productOptionToken = productOption.token.id,
                quantity = 8L,
            ),
            CartItemV2(
                productOptionToken = preorderProductOption.token.id,
                quantity = 8L,
            ),
            CartItemV2(
                productOptionToken = anotherPreorderProductOption.token.id,
                quantity = 2L,
            ),
        )

        retailerUserTester.updateCart(cartItems)
        with(retailerUserTester.getCart().brandCarts.single()) {
            assertFreeShippingThresholdInformationMessage(
                shipmentGroup = shipmentGroups.first(),
                expectedGmvUntilFreeShipping = moneyOf(20_00L, CurrencyUnit.USD),
                isAboveFreeShippingThreshold = false,
            )
            assertFreeShippingThresholdInformationMessage(
                shipmentGroup = shipmentGroups.last(),
                expectedGmvUntilFreeShipping = moneyOf(0L, CurrencyUnit.USD),
                isAboveFreeShippingThreshold = true,
            )
        }
    }

    @Test
    fun `preorder products with past shipping window is considered as ASAP products`() {
        createFreeShippingThresholdForBrand(
            brandToken = brand.token,
            shippingRegions = shippingRegions,
            freeShippingThreshold = moneyOf(120_00L, CurrencyUnit.USD),
        )

        // $80 < $100, $80 + $20 > $100
        val cartItems = listOf(
            CartItemV2(
                productOptionToken = preorderProductOptionWithPastShippingWindow.token.id,
                quantity = 10L,
            ),
        )

        retailerUserTester.updateCart(cartItems)
        with(retailerUserTester.getCart().brandCarts.single()) {
            assertThat(shipmentGroups.first().title).isEqualTo("Ships ASAP")
            assertFreeShippingThresholdInformationMessage(
                shipmentGroup = shipmentGroups.first(),
                expectedGmvUntilFreeShipping = moneyOf(20_00L, CurrencyUnit.USD),
                isAboveFreeShippingThreshold = false,
            )
        }
    }

    @Test
    fun `preorder products with past shipping window is added to ATS shipment for mix of shipping dates`() {
        createFreeShippingThresholdForBrand(
            brandToken = brand.token,
            shippingRegions = shippingRegions,
            freeShippingThreshold = moneyOf(100_00L, CurrencyUnit.USD),
        )

        // $80 < $100, $80 + $20 > $100
        val cartItems = listOf(
            CartItemV2(
                productOptionToken = productOption.token.id,
                quantity = 8L,
            ),
            CartItemV2(
                productOptionToken = preorderProductOption.token.id,
                quantity = 9L,
            ),
            CartItemV2(
                productOptionToken = preorderProductOptionWithPastShippingWindow.token.id,
                quantity = 2L,
            ),
        )

        retailerUserTester.updateCart(cartItems)
        with(retailerUserTester.getCart().brandCarts.single()) {
            assertFreeShippingThresholdInformationMessage(
                shipmentGroup = shipmentGroups.first(),
                expectedGmvUntilFreeShipping = moneyOf(0L, CurrencyUnit.USD),
                isAboveFreeShippingThreshold = true,
            )
            assertFreeShippingThresholdInformationMessage(
                shipmentGroup = shipmentGroups.last(),
                expectedGmvUntilFreeShipping = moneyOf(10_00L, CurrencyUnit.USD),
                isAboveFreeShippingThreshold = false,
            )
        }
    }

    @Test
    fun `a started preorder keeps its own shipment and free shipping threshold until its window ends`() {
        createFreeShippingThresholdForBrand(
            brandToken = brand.token,
            shippingRegions = shippingRegions,
            freeShippingThreshold = moneyOf(120_00L, CurrencyUnit.USD),
        )
        val startedPreorderProductOption = createStartedPreorderProductOption()

        retailerUserTester.updateCart(
            listOf(
                CartItemV2(productOptionToken = productOption.token.id, quantity = 8L),
                CartItemV2(productOptionToken = startedPreorderProductOption.token.id, quantity = 10L),
            ),
        )
        with(retailerUserTester.getCart().brandCarts.single()) {
            assertThat(shipmentGroups).hasSize(2)
            val lastShipmentGroup = shipmentGroups.last()
            assertThat(lastShipmentGroup.title).isEqualTo("Ships by January 7, 2016")
            assertThat(lastShipmentGroup.freeShippingThresholdInformationMessage?.text)
                .isEqualTo("$20 away from free shipping")
            assertThat(lastShipmentGroup.isAboveFreeShippingThreshold).isFalse()
        }
    }

    @Test
    fun `a started preorder shares the in-stock free shipping threshold while the ship date toggle is off`() {
        settingsMutator.writeSingleValue(ENABLE_ONE_SHIPMENT_PER_SHIP_DATE_RETAILER_261103, false)
        createFreeShippingThresholdForBrand(
            brandToken = brand.token,
            shippingRegions = shippingRegions,
            freeShippingThreshold = moneyOf(200_00L, CurrencyUnit.USD),
        )
        val startedPreorderProductOption = createStartedPreorderProductOption()

        retailerUserTester.updateCart(
            listOf(
                CartItemV2(productOptionToken = productOption.token.id, quantity = 8L),
                CartItemV2(productOptionToken = startedPreorderProductOption.token.id, quantity = 10L),
            ),
        )
        with(retailerUserTester.getCart().brandCarts.single()) {
            assertThat(shipmentGroups).hasSize(2)
            val lastShipmentGroup = shipmentGroups.last()
            assertThat(lastShipmentGroup.title).isEqualTo("Ships ASAP")
            assertThat(lastShipmentGroup.freeShippingThresholdInformationMessage?.text)
                .isEqualTo("$20 away from free shipping")
        }
    }

    @Test
    fun `free shipping threshold messaging is shown when below threshold for different currencies`() {
        val euRetailerTester = retailerUserTesterFactory.create(country = Country.LUX, currency = EUR)
        euRetailerTester.setRetailerAddress(AddressFixtures.LUXEMBOURG_ADDRESS)

        createFreeShippingThresholdForBrand(
            brandToken = brand.token,
            shippingRegions = shippingRegions,
            freeShippingThreshold = moneyOf(100_00L, CurrencyUnit.USD),
        )

        // Free shipping threshold = $100 * 0.8 = 80€
        // $10 * 0.8 = 8€ * 9 = 72€ < 80€
        val cartItems = listOf(
            CartItemV2(
                productOptionToken = preorderProductOption.token.id,
                quantity = 9L,
            ),
            CartItemV2(
                productOptionToken = productOption.token.id,
                quantity = 9L,
            ),
        )

        euRetailerTester.updateCart(cartItems)
        with(euRetailerTester.getCart().brandCarts.single()) {
            assertFreeShippingThresholdInformationMessage(
                shipmentGroup = shipmentGroups.first(),
                expectedGmvUntilFreeShipping = moneyOf(8_00L, CurrencyUnit.EUR),
                isAboveFreeShippingThreshold = false,
            )
            assertFreeShippingThresholdInformationMessage(
                shipmentGroup = shipmentGroups.last(),
                expectedGmvUntilFreeShipping = moneyOf(8_00L, CurrencyUnit.EUR),
                isAboveFreeShippingThreshold = false,
            )
        }
    }

    @Test
    fun `free shipping threshold messaging is not shown when below threshold when a higher insider free shipping threshold exists`() {
        setupInsiderFreeShippingThreshold(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand.token,
            minimumOrderAmount = moneyOf(300_00L, CurrencyUnit.USD),
        )

        createFreeShippingThresholdForBrand(
            brandToken = brand.token,
            shippingRegions = shippingRegions,
            freeShippingThreshold = moneyOf(100_00L, CurrencyUnit.USD),
        )

        // $90 < $100 but retailer-brand has insider free shipping threshold
        val cartItems = listOf(
            CartItemV2(
                productOptionToken = preorderProductOption.token.id,
                quantity = 9L,
            ),
            CartItemV2(
                productOptionToken = productOption.token.id,
                quantity = 9L,
            ),
        )
        retailerUserTester.updateCart(cartItems)
        assertFreeShippingThresholdInformationMessageIsNull(retailerUserTester)
    }

    @Test
    fun `free shipping threshold messaging is not shown when below threshold when a lower insider free shipping threshold exists`() {
        setupInsiderFreeShippingThreshold(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand.token,
            minimumOrderAmount = moneyOf(100_00L, CurrencyUnit.USD),
        )

        createFreeShippingThresholdForBrand(
            brandToken = brand.token,
            shippingRegions = shippingRegions,
            freeShippingThreshold = moneyOf(200_00L, CurrencyUnit.USD),
        )

        // $90 < $200 but retailer-brand has insider free shipping threshold
        val cartItems = listOf(
            CartItemV2(
                productOptionToken = preorderProductOption.token.id,
                quantity = 9L,
            ),
            CartItemV2(
                productOptionToken = productOption.token.id,
                quantity = 9L,
            ),
        )
        retailerUserTester.updateCart(cartItems)
        assertFreeShippingThresholdInformationMessageIsNull(retailerUserTester)
    }

    @Test
    fun `free shipping threshold messaging is shown when below threshold when brand has a higher tier promo free shipping`() {
        testSetupHelper.createBrandPromoCollection(
            brandToken = brand.token,
            code = "FREE SHIPPING PROMO",
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    // $200 > $100
                    minimumAmount = moneyOf(200_00L, CurrencyUnit.USD),
                    freeShipping = true,
                ),
            ),
        )

        createFreeShippingThresholdForBrand(
            brandToken = brand.token,
            shippingRegions = shippingRegions,
            freeShippingThreshold = moneyOf(100_00L, CurrencyUnit.USD),
        )

        val cartItems = listOf(
            CartItemV2(
                productOptionToken = preorderProductOption.token.id,
                quantity = 9L,
            ),
            CartItemV2(
                productOptionToken = productOption.token.id,
                quantity = 8L,
            ),
        )

        retailerUserTester.updateCart(cartItems)
        with(retailerUserTester.getCart().brandCarts.single()) {
            assertFreeShippingThresholdInformationMessage(
                shipmentGroup = shipmentGroups.first(),
                expectedGmvUntilFreeShipping = moneyOf(20_00L, CurrencyUnit.USD),
                isAboveFreeShippingThreshold = false,
            )
            assertFreeShippingThresholdInformationMessage(
                shipmentGroup = shipmentGroups.last(),
                expectedGmvUntilFreeShipping = moneyOf(10_00L, CurrencyUnit.USD),
                isAboveFreeShippingThreshold = false,
            )
        }
    }

    @Test
    fun `free shipping threshold messaging is not shown when below threshold when brand has a lower tier promo free shipping applied`() {
        testSetupHelper.createBrandPromoCollection(
            brandToken = brand.token,
            code = "FREE SHIPPING PROMO",
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    // $80 < $100
                    minimumAmount = moneyOf(80_00L, CurrencyUnit.USD),
                    freeShipping = true,
                ),
            ),
        )

        createFreeShippingThresholdForBrand(
            brandToken = brand.token,
            shippingRegions = shippingRegions,
            freeShippingThreshold = moneyOf(100_00L, CurrencyUnit.USD),
        )

        // $90 < $100 but brand has lower tier free shipping applied
        val cartItems = listOf(
            CartItemV2(
                productOptionToken = preorderProductOption.token.id,
                quantity = 9L,
            ),
            CartItemV2(
                productOptionToken = productOption.token.id,
                quantity = 8L,
            ),
        )

        retailerUserTester.updateCart(cartItems)
        assertFreeShippingThresholdInformationMessageIsNull(retailerUserTester)
    }

    @Test
    fun `free shipping threshold messaging is not shown when brand has new arrivals free shipping`() {
        val newBrand = testSetupHelper.createBrand()
        testSetupHelper.createBrandAccount(
            brandToken = newBrand.token,
            featuredNewArrivalsStartAt = clock.currentDateTime(),
        )
        testSetupHelper.updateBrand(newBrand.token) { event ->
            event.copy(shipsFromCountry = Country.USA)
        }
        val newProduct = testSetupHelper.publishProduct(brandToken = newBrand.token)
        val newProductOption = testSetupHelper.createProductOption(newProduct.token)

        createFreeShippingThresholdForBrand(
            brandToken = newBrand.token,
            shippingRegions = shippingRegions,
            freeShippingThreshold = moneyOf(100_00L, CurrencyUnit.USD),
        )

        // $90 < $100
        retailerUserTester.addToCart(newProduct, newProductOption, 10L)
        assertFreeShippingThresholdInformationMessageIsNull(retailerUserTester)

        // new arrivals free shipping expired and brand is now eligible to get free shipping from promo
        clock.advance(FEATURED_NEW_ARRIVALS_DURATION.plus(Duration.standardDays(1)))
        with(retailerUserTester.getCart().brandCarts.single()) {
            assertFreeShippingThresholdInformationMessage(
                shipmentGroup = shipmentGroups.first(),
                expectedGmvUntilFreeShipping = moneyOf(0L, CurrencyUnit.USD),
                isAboveFreeShippingThreshold = true,
            )
        }
    }

    @Test
    fun `free shipping threshold messaging is not shown when brand has new arrivals free shipping via fd incentive`() {
        val newBrand = testSetupHelper.createBrand()
        testSetupHelper.createBrandAccount(
            brandToken = newBrand.token,
            featuredNewArrivalsStartAt = null, // brand does not quality for regular new arrivals free shipping
            fdAdoptionExperience = ELIGIBLE_FOR_INCENTIVE,
            fdAdoptionIncentiveCompletedAt = clock.currentDateTime(),
        )
        testSetupHelper.updateBrand(newBrand.token) { event ->
            event.copy(shipsFromCountry = Country.USA)
        }
        val newProduct = testSetupHelper.publishProduct(brandToken = newBrand.token)
        val newProductOption = testSetupHelper.createProductOption(newProduct.token)

        createFreeShippingThresholdForBrand(
            brandToken = newBrand.token,
            shippingRegions = shippingRegions,
            freeShippingThreshold = moneyOf(100_00L, CurrencyUnit.USD),
        )

        // $90 < $100
        retailerUserTester.addToCart(newProduct, newProductOption, 10L)
        assertFreeShippingThresholdInformationMessageIsNull(retailerUserTester)

        // FD incentive new arrivals free shipping expired and brand is now eligible to get free shipping from promo
        clock.advance(FD_INCENTIVE_REWARD_DURATION.plus(Duration.standardDays(1)))
        with(retailerUserTester.getCart().brandCarts.single()) {
            assertFreeShippingThresholdInformationMessage(
                shipmentGroup = shipmentGroups.first(),
                expectedGmvUntilFreeShipping = moneyOf(0L, CurrencyUnit.USD),
                isAboveFreeShippingThreshold = true,
            )
        }
    }

    @Test
    fun `above free shipping threshold messaging is not shown when above threshold when default address qualifies but shipping address does not`() {
        retailerUserTester.setRetailerShippingAddress(AddressFixtures.CANADA_ADDRESS)

        createFreeShippingThresholdForBrand(
            brandToken = brand.token,
            shippingRegions = shippingRegions,
            freeShippingThreshold = moneyOf(100_00L, CurrencyUnit.USD),
        )

        // $100 >= $100, $130 > $100 but shipping address is in Canada and not in USA
        val cartItems = listOf(
            CartItemV2(
                productOptionToken = preorderProductOption.token.id,
                quantity = 10L,
            ),
            CartItemV2(
                productOptionToken = productOption.token.id,
                quantity = 13L,
            ),
        )

        retailerUserTester.updateCart(cartItems)
        assertFreeShippingThresholdInformationMessageIsNull(retailerUserTester)
    }

    @Test
    fun `above free shipping threshold messaging is shown when above threshold when default address does not qualify but shipping address does`() {
        retailerUserTester.setRetailerDefaultAddress(AddressFixtures.CANADA_ADDRESS)

        createFreeShippingThresholdForBrand(
            brandToken = brand.token,
            shippingRegions = shippingRegions,
            freeShippingThreshold = moneyOf(100_00L, CurrencyUnit.USD),
        )

        // $100 >= $100, $130 > $100 and shipping address is in the USA and not in Canada
        val cartItems = listOf(
            CartItemV2(
                productOptionToken = preorderProductOption.token.id,
                quantity = 10L,
            ),
            CartItemV2(
                productOptionToken = productOption.token.id,
                quantity = 13L,
            ),
        )

        retailerUserTester.updateCart(cartItems)
        with(retailerUserTester.getCart().brandCarts.single()) {
            assertFreeShippingThresholdInformationMessage(
                shipmentGroup = shipmentGroups.first(),
                expectedGmvUntilFreeShipping = moneyOf(0L, CurrencyUnit.USD),
                isAboveFreeShippingThreshold = true,
            )
            assertFreeShippingThresholdInformationMessage(
                shipmentGroup = shipmentGroups.last(),
                expectedGmvUntilFreeShipping = moneyOf(0L, CurrencyUnit.USD),
                isAboveFreeShippingThreshold = true,
            )
        }
    }

    @Test
    fun `free shipping threshold messaging is not shown when below FST and below higher insider threshold`() {
        setupInsiderFreeShippingThreshold(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand.token,
            minimumOrderAmount = moneyOf(450_00L, CurrencyUnit.USD),
        )

        createFreeShippingThresholdForBrand(
            brandToken = brand.token,
            shippingRegions = shippingRegions,
            freeShippingThreshold = moneyOf(350_00L, CurrencyUnit.USD),
        )

        retailerUserTester.updateCart(
            listOf(
                CartItemV2(
                    productOptionToken = productOption.token.id,
                    quantity = 20L,
                ),
            ),
        )
        assertFreeShippingThresholdInformationMessageIsNull(retailerUserTester)
    }

    @Test
    fun `free shipping threshold messaging is not shown when above FST and below higher insider threshold`() {
        setupInsiderFreeShippingThreshold(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand.token,
            minimumOrderAmount = moneyOf(450_00L, CurrencyUnit.USD),
        )

        createFreeShippingThresholdForBrand(
            brandToken = brand.token,
            shippingRegions = shippingRegions,
            freeShippingThreshold = moneyOf(350_00L, CurrencyUnit.USD),
        )

        retailerUserTester.updateCart(
            listOf(
                CartItemV2(
                    productOptionToken = productOption.token.id,
                    quantity = 40L,
                ),
            ),
        )
        assertFreeShippingThresholdInformationMessageIsNull(retailerUserTester)
    }

    @Test
    fun `free shipping threshold messaging is not shown when above FST and above higher insider threshold`() {
        setupInsiderFreeShippingThreshold(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand.token,
            minimumOrderAmount = moneyOf(450_00L, CurrencyUnit.USD),
        )

        createFreeShippingThresholdForBrand(
            brandToken = brand.token,
            shippingRegions = shippingRegions,
            freeShippingThreshold = moneyOf(350_00L, CurrencyUnit.USD),
        )

        retailerUserTester.updateCart(
            listOf(
                CartItemV2(
                    productOptionToken = productOption.token.id,
                    quantity = 50L,
                ),
            ),
        )
        assertFreeShippingThresholdInformationMessageIsNull(retailerUserTester)
    }

    @Test
    fun `free shipping threshold messaging is not shown when below FST and below lower insider threshold`() {
        setupInsiderFreeShippingThreshold(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand.token,
            minimumOrderAmount = moneyOf(250_00L, CurrencyUnit.USD),
        )

        createFreeShippingThresholdForBrand(
            brandToken = brand.token,
            shippingRegions = shippingRegions,
            freeShippingThreshold = moneyOf(350_00L, CurrencyUnit.USD),
        )

        retailerUserTester.updateCart(
            listOf(
                CartItemV2(
                    productOptionToken = productOption.token.id,
                    quantity = 20L,
                ),
            ),
        )
        assertFreeShippingThresholdInformationMessageIsNull(retailerUserTester)
    }

    @Test
    fun `free shipping threshold messaging is not shown when below FST and above lower insider threshold`() {
        setupInsiderFreeShippingThreshold(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand.token,
            minimumOrderAmount = moneyOf(250_00L, CurrencyUnit.USD),
        )

        createFreeShippingThresholdForBrand(
            brandToken = brand.token,
            shippingRegions = shippingRegions,
            freeShippingThreshold = moneyOf(350_00L, CurrencyUnit.USD),
        )

        retailerUserTester.updateCart(
            listOf(
                CartItemV2(
                    productOptionToken = productOption.token.id,
                    quantity = 30L,
                ),
            ),
        )
        assertFreeShippingThresholdInformationMessageIsNull(retailerUserTester)
    }

    @Test
    fun `free shipping threshold messaging is not shown when above FST and above lower insider threshold`() {
        setupInsiderFreeShippingThreshold(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand.token,
            minimumOrderAmount = moneyOf(250_00L, CurrencyUnit.USD),
        )

        createFreeShippingThresholdForBrand(
            brandToken = brand.token,
            shippingRegions = shippingRegions,
            freeShippingThreshold = moneyOf(350_00L, CurrencyUnit.USD),
        )

        retailerUserTester.updateCart(
            listOf(
                CartItemV2(
                    productOptionToken = productOption.token.id,
                    quantity = 40L,
                ),
            ),
        )
        assertFreeShippingThresholdInformationMessageIsNull(retailerUserTester)
    }

    @Test
    fun `free shipping threshold messaging is shown when below FST and below higher brand promo free shipping threshold`() {
        testSetupHelper.createBrandPromoCollection(
            brandToken = brand.token,
            code = "FREE SHIPPING PROMO",
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(450_00L, CurrencyUnit.USD),
                    freeShipping = true,
                ),
            ),
        )

        createFreeShippingThresholdForBrand(
            brandToken = brand.token,
            shippingRegions = shippingRegions,
            freeShippingThreshold = moneyOf(350_00L, CurrencyUnit.USD),
        )

        retailerUserTester.updateCart(
            listOf(
                CartItemV2(
                    productOptionToken = productOption.token.id,
                    quantity = 20L,
                ),
            ),
        )
        with(retailerUserTester.getCart().brandCarts.single()) {
            assertThat(total).isEqualTo(moneyOf(200_00L, CurrencyUnit.USD))
            assertThat(freeShippingReason).isNull()
            assertFreeShippingThresholdInformationMessage(
                shipmentGroup = shipmentGroups.first(),
                expectedGmvUntilFreeShipping = moneyOf(150_00L, CurrencyUnit.USD),
                isAboveFreeShippingThreshold = false,
            )
        }
    }

    private fun setupInsiderFreeShippingThreshold(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        minimumOrderAmount: FaireMoney,
    ) {
        membershipUtils.grantMembershipEligibility(
            retailerToken = retailerToken,
            bucketCode = MembershipEligibility.MOCK_V4_1999,
        )
        testSetupHelper.createMembership(
            retailerToken = retailerToken,
            state = Membership.State.ACTIVE,
        )
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = retailerToken,
            brandToken = brandToken,
            applicableBenefits = ApplicableMembershipBenefits(
                benefits = listOf(INSIDER_FREE_SHIPPING_WITH_THRESHOLD),
                minimumOrderAmount = minimumOrderAmount,
            ),
        )
    }

    private fun createFreeShippingThresholdForBrand(
        brandToken: Token<BRAND>,
        shippingRegions: List<ShippingRegion> = listOf(),
        freeShippingThreshold: FaireMoney,
    ): BrandShippingZoneEvent {
        return testSetupHelper.createBrandShippingZone(
            brandToken = brandToken,
            shippingRateCard = shippingRateCard,
            shippingRegions = shippingRegions,
            freeShippingThreshold = freeShippingThreshold,
        )
    }

    private fun assertFreeShippingThresholdInformationMessage(
        shipmentGroup: ShipmentGroup,
        expectedGmvUntilFreeShipping: FaireMoney,
        isAboveFreeShippingThreshold: Boolean = false,
    ) {
        val formattedMoney = moneyFormatter.format(expectedGmvUntilFreeShipping, showCents = NONZERO)
        val expectedText = if (isAboveFreeShippingThreshold) {
            "Free shipping unlocked!"
        } else {
            "$formattedMoney away from free shipping"
        }
        with(shipmentGroup.freeShippingThresholdInformationMessage!!) {
            assertThat(type).isEqualTo(GUARANTEED_FREE_SHIPPING_THRESHOLD)
            assertThat(text).isEqualTo(expectedText)
            assertThat(iconUrl).isEqualTo("https://cdn.faire.com/fastly/free-shipping-thresholds-icon.png")
        }
        assertThat(shipmentGroup.isAboveFreeShippingThreshold).isEqualTo(isAboveFreeShippingThreshold)
    }

    private fun createStartedPreorderProductOption(): ProductOptionEvent {
        val startedPreorderProduct = testSetupHelper.publishProduct(
            brandToken = brand.token,
            preorderable = true,
            expectedShipDate = clock.currentDateTime().minusDays(1),
            expectedShipWindowDays = 7,
        )
        return testSetupHelper.createProductOption(
            productToken = startedPreorderProduct.token,
            orderabilityType = ProductOption.OrderabilityType.PREORDER,
            expectedShipDate = clock.currentDateTime().minusDays(1),
            expectedShipWindowDays = 7,
        )
    }

    private fun assertFreeShippingThresholdInformationMessageIsNull(retailerUser: RetailerUserTester) {
        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(shipmentGroups).allMatch { it.freeShippingThresholdInformationMessage == null }
        }
    }
}
