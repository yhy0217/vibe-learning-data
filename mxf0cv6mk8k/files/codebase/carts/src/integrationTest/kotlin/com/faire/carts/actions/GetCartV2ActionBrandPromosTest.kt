package com.faire.carts.actions

import com.faire.address.Country.CAN
import com.faire.address.Country.FRA
import com.faire.address.Country.GBR
import com.faire.address.Country.USA
import com.faire.address.GeoConstraints.EU_GEOCONSTRAINT
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.brand.NewArrivalsBrandFetcher.Companion.FD_INCENTIVE_REWARD_DURATION
import com.faire.brand.NewArrivalsBrandFetcher.Companion.FEATURED_NEW_ARRIVALS_DURATION
import com.faire.brand.NewArrivalsBrandFetcher.Companion.FEATURED_NEW_ARRIVALS_DURATION_LOW_FYV
import com.faire.brand.promos.BrandPromoCollectionEvent
import com.faire.carts.CartSetting.ENABLE_CART_FILTER_IMPROVEMENTS_260202
import com.faire.carts.CartSetting.ENABLE_CART_PROMO_IMPROVEMENTS_260506
import com.faire.carts.CoreCartSetting.ENABLE_ON_SALE_CART_PRIORITIZATION_261202
import com.faire.carts.PrePackTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.singleAddedItemToken
import com.faire.carts.test.BrandBuilder
import com.faire.carts.test.ProductBuilder
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.VariationFields
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toDateTime
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToFaireMoney
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.money.FakeConversionRateRetriever
import com.faire.proto.brand.featured_new_arrivals.FaireDirectAdoptionExperience.Experience.ELIGIBLE_FOR_INCENTIVE
import com.faire.proto.brand.onboarding.BrandFirstYearValueClassification
import com.faire.proto.carts.BrandCartV2.State.BELOW_MINIMUM
import com.faire.proto.data.BrandOrder.State.CANCELED
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ONLY_IMMEDIATE_PRODUCTS
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED
import com.faire.proto.data.BrandPromoCollection.RetailerAudience.EXISTING_RETAILERS
import com.faire.proto.data.BrandPromoCollection.State.ACTIVE
import com.faire.proto.data.BrandPromoCollection.State.EXPIRED
import com.faire.proto.data.BrandPromoCollection.State.PENDING
import com.faire.proto.data.CurrentPromotionalEventResponse
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Offer.RetailerOfferName.OPENING_ORDER_DISCOUNT
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductOption.Price
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.joda.time.Duration
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit.DAYS
import java.util.concurrent.TimeUnit.HOURS

@Suppress("LargeClass")
@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetCartV2ActionBrandPromosTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var prePackTestUtils: PrePackTestUtils

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var conversionRateRetriever: FakeConversionRateRetriever

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLE_ON_SALE_CART_PRIORITIZATION_261202, false)
    }

    @Test
    fun `show promos to existing retailer audience`() {
        val brand = testSetupHelper.createBrand()
        testSetupHelper.createBrandPromoCollection(
            brand.token,
            code = "EXISTING_ONLY",
            endAt = clock.currentDateTime().plusDays(10),
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(100_00L, USD),
                    discountCents = 10_00L,
                ),
            ),
            retailerAudience = EXISTING_RETAILERS,
        )

        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(product.token)

        val retailerUser = retailerUserTesterFactory.create()

        val otherBrand = testSetupHelper.createBrand()
        testSetupHelper.createBrandOrder(retailerUser.retailerToken, otherBrand.token)

        retailerUser.addToCart(product, productOption, 11)

        // Can't use the promo even if they're an existing retailer for another brand
        assertThat(retailerUser.getCart().brandCarts.single().brandPromos).isEmpty()

        val orderEvent = testSetupHelper.createBrandOrder(retailerUser.retailerToken, brand.token)

        // Can see the promo after they have a processing order

        with(retailerUser.getCart().brandCarts.single().brandPromos.single()) {
            assertThat(minimumAmount).isEqualTo(moneyOf(100_00L, USD))
            assertThat(discountAmount).isEqualTo(moneyOf(10_00L, USD))
        }

        // Can't see the promo when only order with the brand is canceled

        eventBus.simulatePublish(orderEvent.copy(version = orderEvent.version + 1, state = CANCELED))

        assertThat(retailerUser.getCart().brandCarts.single().brandPromos).isEmpty()

        // Can use the promo after they have another processing order

        testSetupHelper.createBrandOrder(retailerUser.retailerToken, brand.token)

        with(retailerUser.getCart().brandCarts.single().brandPromos.single()) {
            assertThat(minimumAmount).isEqualTo(moneyOf(100_00L, USD))
            assertThat(discountAmount).isEqualTo(moneyOf(10_00L, USD))
        }
    }

    @Test
    fun `checkout maker promo discount and free shipping`() {
        val brand = testSetupHelper.createBrand()
        testSetupHelper.createBrandPromoCollection(
            brand.token,
            endAt = clock.currentDateTime().plusDays(10),
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(100_00L, USD),
                    discountCents = 10_00L,
                    freeShipping = true,
                ),
            ),
        )

        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(product.token)

        val retailerUser = retailerUserTesterFactory.create()

        retailerUser.addToCart(product, productOption, 11)

        assertThat(retailerUser.getCart().brandCarts.single().promoDescription!!.earnedPromoOrMinimumDescription)
            .isEqualTo("You got $10 off & free shipping!")
    }

    @Test
    fun `cart details promo copy uses promo experiment when filter experiment is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_CART_FILTER_IMPROVEMENTS_260202, false)
        settingsMutator.writeSingleValue(ENABLE_CART_PROMO_IMPROVEMENTS_260506, true)

        val brand = testSetupHelper.createBrand()
        testSetupHelper.createBrandPromoCollection(
            brand.token,
            endAt = clock.currentDateTime().plusDays(10),
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(100_00L, USD),
                    discountCents = 10_00L,
                ),
            ),
        )
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(product.token)
        val retailerUser = retailerUserTesterFactory.create()
        retailerUser.addToCart(product, productOption)

        assertThat(retailerUser.getCart().brandCarts.single().promoDescription!!.actionPromoOrMinimumDescription)
            .isEqualTo("Add $90 for $10 off")

        settingsMutator.writeSingleValue(ENABLE_CART_PROMO_IMPROVEMENTS_260506, false)

        assertThat(retailerUser.getCart().brandCarts.single().promoDescription!!.actionPromoOrMinimumDescription)
            .isEqualTo("$90 away from $10 off")
    }

    @Test
    fun `new arrivals free shipping rule affects action promo text to hide free shipping part`() {
        val brand = testSetupHelper.createBrand()
        testSetupHelper.createBrandAccount(
            brandToken = brand.token,
            featuredNewArrivalsStartAt = clock.currentDateTime(),
        )
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(product.token)

        testSetupHelper.createBrandPromoCollection(
            brand.token,
            endAt = clock.currentDateTime().plusDays(200),
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(100_00L, USD),
                    discountCents = 10_00L,
                    freeShipping = true,
                ),
            ),
        )

        val retailerUser = retailerUserTesterFactory.create()

        retailerUser.addToCart(product, productOption)

        assertThat(retailerUser.getCart().brandCarts.single().promoDescription!!.actionPromoOrMinimumDescription)
            .isEqualTo("Add $90 for $10 off") // free shipping is already given by New Arrivals free shipping rule

        clock.advance(FEATURED_NEW_ARRIVALS_DURATION.plus(Duration.standardDays(1)))

        assertThat(retailerUser.getCart().brandCarts.single().promoDescription!!.actionPromoOrMinimumDescription)
            .isEqualTo("Add $90 for $10 off & free shipping") // free shipping would be given by brand promo
    }

    @Test
    fun `new arrivals fd incentive free shipping rule affects action promo text to hide free shipping part`() {
        val brand = testSetupHelper.createBrand()
        testSetupHelper.createBrandAccount(
            brandToken = brand.token,
            featuredNewArrivalsStartAt = null, // brand does not qualify for normal new arrivals free shipping
            fdAdoptionExperience = ELIGIBLE_FOR_INCENTIVE,
            fdAdoptionIncentiveCompletedAt = clock.currentDateTime(),
        )
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(product.token)

        testSetupHelper.createBrandPromoCollection(
            brand.token,
            endAt = clock.currentDateTime().plusDays(200),
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(100_00L, USD),
                    discountCents = 10_00L,
                    freeShipping = true,
                ),
            ),
        )

        val retailerUser = retailerUserTesterFactory.create()

        retailerUser.addToCart(product, productOption)

        assertThat(retailerUser.getCart().brandCarts.single().promoDescription!!.actionPromoOrMinimumDescription)
            .isEqualTo("Add $90 for $10 off") // free shipping is already given by FD Incentive new arrivals rule

        clock.advance(FD_INCENTIVE_REWARD_DURATION.plus(Duration.standardDays(1)))

        assertThat(retailerUser.getCart().brandCarts.single().promoDescription!!.actionPromoOrMinimumDescription)
            .isEqualTo("Add $90 for $10 off & free shipping") // free shipping would be given by brand promo
    }

    @Test
    fun `new arrivals with fd incentive free shipping rule affects action promo text to hide free shipping part`() {
        val brand = testSetupHelper.createBrand()
        testSetupHelper.createBrandAccount(
            brandToken = brand.token,
            featuredNewArrivalsStartAt = clock.currentDateTime(),
            fdAdoptionExperience = ELIGIBLE_FOR_INCENTIVE,
            fdAdoptionIncentiveCompletedAt = clock.currentDateTime(),
        )
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(product.token)

        testSetupHelper.createBrandPromoCollection(
            brand.token,
            endAt = clock.currentDateTime().plusDays(200),
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(100_00L, USD),
                    discountCents = 10_00L,
                    freeShipping = true,
                ),
            ),
        )

        val retailerUser = retailerUserTesterFactory.create()

        retailerUser.addToCart(product, productOption)

        assertThat(retailerUser.getCart().brandCarts.single().promoDescription!!.actionPromoOrMinimumDescription)
            .isEqualTo("Add $90 for $10 off") // free shipping is already given by New Arrivals free shipping rule

        clock.advance(FEATURED_NEW_ARRIVALS_DURATION.plus(Duration.standardDays(1)))

        assertThat(retailerUser.getCart().brandCarts.single().promoDescription!!.actionPromoOrMinimumDescription)
            .isEqualTo("Add $90 for $10 off") // still free shipping is already given by New Arrivals free shipping rule

        clock.advance(FD_INCENTIVE_REWARD_DURATION)

        assertThat(retailerUser.getCart().brandCarts.single().promoDescription!!.actionPromoOrMinimumDescription)
            .isEqualTo("Add $90 for $10 off & free shipping") // free shipping would be given by brand promo
    }

    @Test
    fun `LOW FYV brand gets 10-day new arrivals free shipping instead of 21 days`() {
        val brand = testSetupHelper.createBrand()
        testSetupHelper.createBrandFirstYearValueClassification(
            brandToken = brand.token,
            classification = BrandFirstYearValueClassification.LOW,
        )
        testSetupHelper.createBrandAccount(
            brandToken = brand.token,
            featuredNewArrivalsStartAt = clock.currentDateTime(),
        )
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(product.token)

        testSetupHelper.createBrandPromoCollection(
            brand.token,
            endAt = clock.currentDateTime().plusDays(200),
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(100_00L, USD),
                    discountCents = 10_00L,
                    freeShipping = true,
                ),
            ),
        )

        val retailerUser = retailerUserTesterFactory.create()

        retailerUser.addToCart(product, productOption)

        assertThat(retailerUser.getCart().brandCarts.single().promoDescription!!.actionPromoOrMinimumDescription)
            .isEqualTo("Add $90 for $10 off") // free shipping is already given by New Arrivals free shipping rule (10 days for LOW FYV)

        // Advance by 10 days (LOW FYV duration) + 1 day to move past the new arrivals period
        clock.advance(FEATURED_NEW_ARRIVALS_DURATION_LOW_FYV.plus(Duration.standardDays(1)))

        assertThat(retailerUser.getCart().brandCarts.single().promoDescription!!.actionPromoOrMinimumDescription)
            .isEqualTo("Add $90 for $10 off & free shipping") // NEW arrivals free shipping has expired, so brand promo free shipping is now shown
    }

    @Test
    fun `STANDARD FYV brand gets 21-day new arrivals free shipping`() {
        val brand = testSetupHelper.createBrand()
        testSetupHelper.createBrandFirstYearValueClassification(
            brandToken = brand.token,
            classification = BrandFirstYearValueClassification.STANDARD,
        )
        testSetupHelper.createBrandAccount(
            brandToken = brand.token,
            featuredNewArrivalsStartAt = clock.currentDateTime(),
        )
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(product.token)

        testSetupHelper.createBrandPromoCollection(
            brand.token,
            endAt = clock.currentDateTime().plusDays(200),
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(100_00L, USD),
                    discountCents = 10_00L,
                    freeShipping = true,
                ),
            ),
        )

        val retailerUser = retailerUserTesterFactory.create()

        retailerUser.addToCart(product, productOption)

        assertThat(retailerUser.getCart().brandCarts.single().promoDescription!!.actionPromoOrMinimumDescription)
            .isEqualTo("Add $90 for $10 off") // free shipping is already given by New Arrivals free shipping rule (21 days for STANDARD FYV)

        // Advance by 21 days (STANDARD FYV duration) + 1 day to move past the new arrivals period
        clock.advance(FEATURED_NEW_ARRIVALS_DURATION.plus(Duration.standardDays(1)))

        assertThat(retailerUser.getCart().brandCarts.single().promoDescription!!.actionPromoOrMinimumDescription)
            .isEqualTo("Add $90 for $10 off & free shipping") // NEW arrivals free shipping has expired, so brand promo free shipping is now shown
    }

    @Test
    fun `LOW FYV brand with FD incentive gets extended 10-day free shipping period`() {
        val brand = testSetupHelper.createBrand()
        testSetupHelper.createBrandFirstYearValueClassification(
            brandToken = brand.token,
            classification = BrandFirstYearValueClassification.LOW,
        )
        testSetupHelper.createBrandAccount(
            brandToken = brand.token,
            featuredNewArrivalsStartAt = clock.currentDateTime(),
            fdAdoptionExperience = ELIGIBLE_FOR_INCENTIVE,
            fdAdoptionIncentiveCompletedAt = clock.currentDateTime(),
        )
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(product.token)

        testSetupHelper.createBrandPromoCollection(
            brand.token,
            endAt = clock.currentDateTime().plusDays(200),
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(100_00L, USD),
                    discountCents = 10_00L,
                    freeShipping = true,
                ),
            ),
        )

        val retailerUser = retailerUserTesterFactory.create()

        retailerUser.addToCart(product, productOption)

        assertThat(retailerUser.getCart().brandCarts.single().promoDescription!!.actionPromoOrMinimumDescription)
            .isEqualTo("Add $90 for $10 off") // free shipping is already given by New Arrivals free shipping rule

        // Advance by 10 days (LOW FYV featured duration) + 1 day
        clock.advance(FEATURED_NEW_ARRIVALS_DURATION_LOW_FYV.plus(Duration.standardDays(1)))

        assertThat(retailerUser.getCart().brandCarts.single().promoDescription!!.actionPromoOrMinimumDescription)
            .isEqualTo("Add $90 for $10 off") // still free shipping is given by FD Incentive extension

        // Advance by FD Incentive duration
        clock.advance(FD_INCENTIVE_REWARD_DURATION)

        assertThat(retailerUser.getCart().brandCarts.single().promoDescription!!.actionPromoOrMinimumDescription)
            .isEqualTo("Add $90 for $10 off & free shipping") // free shipping would be given by brand promo (all NEW arrivals periods expired)
    }

    @Test
    fun `STANDARD FYV brand with FD incentive gets extended 21-day free shipping period`() {
        val brand = testSetupHelper.createBrand()
        testSetupHelper.createBrandFirstYearValueClassification(
            brandToken = brand.token,
            classification = BrandFirstYearValueClassification.STANDARD,
        )
        testSetupHelper.createBrandAccount(
            brandToken = brand.token,
            featuredNewArrivalsStartAt = clock.currentDateTime(),
            fdAdoptionExperience = ELIGIBLE_FOR_INCENTIVE,
            fdAdoptionIncentiveCompletedAt = clock.currentDateTime(),
        )
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(product.token)

        testSetupHelper.createBrandPromoCollection(
            brand.token,
            endAt = clock.currentDateTime().plusDays(200),
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(100_00L, USD),
                    discountCents = 10_00L,
                    freeShipping = true,
                ),
            ),
        )

        val retailerUser = retailerUserTesterFactory.create()

        retailerUser.addToCart(product, productOption)

        assertThat(retailerUser.getCart().brandCarts.single().promoDescription!!.actionPromoOrMinimumDescription)
            .isEqualTo("Add $90 for $10 off") // free shipping is already given by New Arrivals free shipping rule

        // Advance by 21 days (STANDARD FYV featured duration) + 1 day
        clock.advance(FEATURED_NEW_ARRIVALS_DURATION.plus(Duration.standardDays(1)))

        assertThat(retailerUser.getCart().brandCarts.single().promoDescription!!.actionPromoOrMinimumDescription)
            .isEqualTo("Add $90 for $10 off") // still free shipping is given by FD Incentive extension

        // Advance by FD Incentive duration
        clock.advance(FD_INCENTIVE_REWARD_DURATION)

        assertThat(retailerUser.getCart().brandCarts.single().promoDescription!!.actionPromoOrMinimumDescription)
            .isEqualTo("Add $90 for $10 off & free shipping") // free shipping would be given by brand promo (all NEW arrivals periods expired)
    }

    @Test
    fun `catalog and product promos stack appropriately for mixed-shipping products`() {
        val brand = testSetupHelper.createBrand()
        testSetupHelper.createBrandPromoCollection(
            brand.token,
            endAt = clock.currentDateTime().plusDays(14),
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(150_00L, USD),
                    discountBps = 10_00L,
                ),
            ),
            productShipAvailability = ONLY_IMMEDIATE_PRODUCTS,
        )

        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val atsProductOption = testSetupHelper.createProductOption(product.token, orderabilityType = IMMEDIATE)
        val preorderProductOption = testSetupHelper.createProductOption(
            product.token,
            orderabilityType = PREORDER,
            prices = listOf(
                Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(20_00L, USD),
                    retailPrice = moneyOf(40_00L, USD),
                ),
            ),
        )

        testSetupHelper.createProductBrandPromo(
            product.token,
            brand.token,
            discountBps = 20_00L,
        )

        val retailerUser = retailerUserTesterFactory.create()

        retailerUser.addToCart(product, atsProductOption, 10)
        retailerUser.addToCart(product, preorderProductOption, 10)

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(total).isEqualTo(moneyOf(240_00L, USD)) // (100 + 200) * 0.8 = 240
            assertThat(availableToShipTotal).isEqualTo(moneyOf(80_00L, USD)) // 100 * 0.8
            assertThat(amountBelowMinimum).isEqualTo(moneyOf(-140_00L, USD)) // 100 - 240
            assertThat(amountOverMaximum).isEqualTo(moneyOf(-9760_00L, USD)) // 240 - 10_000
        }
    }

    @Test
    fun `brand promotion eligibility is correctly calculated for retailers from different countries`() {
        conversionRateRetriever.configureRate(USD, EUR, 1.0)
        conversionRateRetriever.configureRate(USD, CAD, 1.0)
        conversionRateRetriever.configureRate(USD, GBP, 1.0)

        val brand = testSetupHelper.createBrand()
        val promoCollection = testSetupHelper.createBrandPromoCollection(
            brand.token,
            endAt = clock.currentDateTime().plusDays(14),
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(100_00L, USD),
                    discountBps = 10_00L,
                ),
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(200_00L, USD),
                    discountBps = 20_00L,
                ),
            ),
        )

        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(product.token)

        val usRetailer = retailerUserTesterFactory.create()
        val caRetailer = retailerUserTesterFactory.create(country = CAN, currency = CAD)
        val gbRetailer = retailerUserTesterFactory.create(country = GBR, currency = GBP)
        val frRetailer = retailerUserTesterFactory.create(country = FRA, currency = EUR)

        val retailersAndCurrencies = setOf(
            Pair(usRetailer, USD),
            Pair(caRetailer, CAD),
            Pair(gbRetailer, GBP),
            Pair(frRetailer, EUR),
        )

        for ((retailerUser, currency) in retailersAndCurrencies) {
            val cartItemToken = retailerUser.addToCart(product, productOption, 5).singleAddedItemToken()

            // Cart contains USD $50
            assertThat(retailerUser.getCart().brandCarts.single().brandPromo).isNull()

            // Cart contains USD $100
            retailerUser.updateCart(cartItemToken, 10)

            val brandPromo = retailerUser.getCart().brandCarts.single().brandPromo!!
            assertThat(brandPromo.token).isEqualTo(promoCollection.brandPromos[0].token.id)
            assertThat(brandPromo.minimumAmount).isEqualToFaireMoney(moneyOf(100_00L, currency))
            assertThat(brandPromo.discountBps).isEqualTo(10_00L)

            // Cart contains USD $100
            retailerUser.updateCart(cartItemToken, 20)

            val brandPromo2 = retailerUser.getCart().brandCarts.single().brandPromo!!
            assertThat(brandPromo2.token).isEqualTo(promoCollection.brandPromos[1].token.id)
            assertThat(brandPromo2.minimumAmount).isEqualToFaireMoney(moneyOf(200_00L, currency))
            assertThat(brandPromo2.discountBps).isEqualTo(20_00L)
        }
    }

    @Test
    fun `promotion descriptions are correct for retailers from different countries`() {
        val brand = testSetupHelper.createBrand()
        testSetupHelper.createBrandPromoCollection(
            brand.token,
            endAt = clock.currentDateTime().plusDays(14),
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(100_00L, USD),
                    discountCents = 10_00L,
                ),
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(200_00L, USD),
                    discountCents = 20_00L,
                ),
            ),
        )

        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(product.token)

        val usRetailer = retailerUserTesterFactory.create()
        val caRetailer = retailerUserTesterFactory.create(country = CAN, currency = USD)
        val gbRetailer = retailerUserTesterFactory.create(country = GBR, currency = GBP)
        val frRetailer = retailerUserTesterFactory.create(country = FRA, currency = EUR)

        for (retailerUser in setOf(usRetailer, caRetailer, gbRetailer, frRetailer)) {
            retailerUser.addToCart(product, productOption, 10)
        }

        with(usRetailer.getCart().brandCarts.single().promoDescription!!) {
            assertThat(earnedPromoOrMinimumDescription).isEqualTo("You got $10 off!")
            assertThat(actionPromoOrMinimumDescription).contains("$20 off")
        }

        with(caRetailer.getCart().brandCarts.single().promoDescription!!) {
            assertThat(earnedPromoOrMinimumDescription).isEqualTo("You got US$10 off!")
            assertThat(actionPromoOrMinimumDescription).contains("US$20 off")
        }

        caRetailer.currencyOverride = CAD

        with(caRetailer.getCart().brandCarts.single().promoDescription!!) {
            assertThat(earnedPromoOrMinimumDescription).isEqualTo("You got $13 off!")
            assertThat(actionPromoOrMinimumDescription).contains("$26 off")
        }

        with(gbRetailer.getCart().brandCarts.single().promoDescription!!) {
            assertThat(earnedPromoOrMinimumDescription).isEqualTo("You got £7 off!")
            assertThat(actionPromoOrMinimumDescription).contains("£14 off")
        }

        with(frRetailer.getCart().brandCarts.single().promoDescription!!) {
            assertThat(earnedPromoOrMinimumDescription).isEqualTo("You got €8 off!")
            assertThat(actionPromoOrMinimumDescription).contains("€16 off")
        }
    }

    @Test
    fun `multiple products can be on independent promotional amounts for a brand`() {
        val brand = testSetupHelper.createBrand()

        val product1 = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption1 = testSetupHelper.createProductOption(product1.token)

        val product2 = testSetupHelper.publishProduct(
            brandToken = brand.token,
            testerPrices = listOf(
                ProductEvent.TesterPrice(
                    version = 0L,
                    country = USA,
                    countryGroup = null,
                    testerPrice = moneyOf(10_00L, USD),
                ),
            ),
        )
        val productOption2 = testSetupHelper.createProductOption(
            product2.token,
            prices = listOf(
                Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(20_00L, USD),
                    retailPrice = moneyOf(35_00L, USD),
                ),
            ),
            hasTesters = true,
        )

        testSetupHelper.createProductBrandPromo(product1.token, brand.token, discountBps = 30_00L)
        testSetupHelper.createProductBrandPromo(product2.token, brand.token, discountBps = 10_00L)

        val retailerUser = retailerUserTesterFactory.create()

        retailerUser.addToCart(product1, productOption1, 10)
        retailerUser.addToCart(
            product = product2,
            productOption = productOption2,
            quantity = 30,
        )

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(total).isEqualTo(moneyOf(619_00L, USD)) // $10 * 10 * 0.7 + ($20 * 30 + $10) * 0.9
            assertThat(availableToShipTotal).isEqualTo(moneyOf(619_00, USD)) // 100 * 0.8
            assertThat(amountBelowMinimum).isEqualTo(moneyOf(-519_00L, USD)) // 100 - 619
            assertThat(amountOverMaximum).isEqualTo(moneyOf(-9381_00L, USD)) // 619 - 10_000
        }
    }

    @Test
    fun `product promotions are only applied to products on promotion`() {
        val brand = testSetupHelper.createBrand()

        val product1 = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption1 = testSetupHelper.createProductOption(product1.token)

        val product2 = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption2 = testSetupHelper.createProductOption(
            product2.token,
            prices = listOf(
                Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(20_00L, USD),
                    retailPrice = moneyOf(35_00L, USD),
                ),
            ),
        )

        testSetupHelper.createProductBrandPromo(product1.token, brand.token, discountBps = 30_00L)

        val retailerUser = retailerUserTesterFactory.create()

        retailerUser.addToCart(product1, productOption1, 10)
        retailerUser.addToCart(product2, productOption2, 30)

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(total).isEqualTo(moneyOf(670_00L, USD)) // $10 * 10 * 0.7 + $20 * 30
            assertThat(availableToShipTotal).isEqualTo(moneyOf(670_00L, USD))
            assertThat(amountBelowMinimum).isEqualTo(moneyOf(-570_00L, USD)) // 100 - 670
            assertThat(amountOverMaximum).isEqualTo(moneyOf(-9330_00L, USD)) // 670 - 10_000
        }
    }

    @Test
    @RunJobs
    fun `BrandCartV2 changes corresponding to PLP state from pending to active to expired`() {
        val brand = testSetupHelper.createBrand()

        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(product.token)
        val productBrandPromo = testSetupHelper.createProductBrandPromo(
            product.token,
            brand.token,
            discountBps = 40_00L,
            startAt = clock.currentDateTime().plusDays(1),
            endAt = clock.currentDateTime().plusDays(3),
        )

        val retailerUser = retailerUserTesterFactory.create()
        retailerUser.addToCart(product, productOption, 60)

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(total).isEqualTo(moneyOf(600_00L, USD))
            assertThat(availableToShipTotal).isEqualTo(moneyOf(600_00L, USD))
            assertThat(amountBelowMinimum).isEqualTo(moneyOf(-500_00L, USD))
            assertThat(amountOverMaximum).isEqualTo(moneyOf(-9400_00L, USD))
        }

        clock.advance(2, DAYS)
        testSetupHelper.updateBrandPromoCollection(productBrandPromo.token) { event ->
            event.copy(state = ACTIVE)
        }

        // Product has active PLP
        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(total).isEqualTo(moneyOf(360_00L, USD))
            assertThat(availableToShipTotal).isEqualTo(moneyOf(360_00L, USD))
            assertThat(amountBelowMinimum).isEqualTo(moneyOf(-260_00L, USD))
            assertThat(amountOverMaximum).isEqualTo(moneyOf(-9640_00L, USD))
        }

        clock.advance(2, DAYS)
        testSetupHelper.updateBrandPromoCollection(productBrandPromo.token) { event ->
            event.copy(state = EXPIRED)
        }

        // PLP expired
        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(total).isEqualTo(moneyOf(600_00L, USD))
            assertThat(availableToShipTotal).isEqualTo(moneyOf(600_00L, USD))
            assertThat(amountBelowMinimum).isEqualTo(moneyOf(-500_00L, USD))
            assertThat(amountOverMaximum).isEqualTo(moneyOf(-9400_00L, USD))
        }
    }

    @Test
    fun `BrandCartV2 amountBelowMinimum is based on discounted value`() {
        val brand = testSetupHelper.createBrand()

        val product1 = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption1 = testSetupHelper.createProductOption(product1.token)
        testSetupHelper.createProductBrandPromo(
            product1.token,
            brand.token,
            discountBps = 40_00L,
        )

        val product2 = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption2 = testSetupHelper.createProductOption(
            product2.token,
            prices = listOf(
                Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(50_00L, USD),
                    retailPrice = moneyOf(100_00L, USD),
                ),
            ),
        )
        testSetupHelper.createProductBrandPromo(
            product2.token,
            brand.token,
            discountBps = 20_00L,
        )

        val retailerUser = retailerUserTesterFactory.create()
        retailerUser.addToCart(product2, productOption2, 2) // $50 * 2 * 0.8 = $80
        retailerUser.addToCart(
            product = product1,
            productOption = productOption1,
            quantity = 3,
        ) // $10 * 3 * 0.6 = $18

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(total).isEqualTo(moneyOf(98_00L, USD))
            assertThat(amountBelowMinimum).isEqualTo(moneyOf(2_00L, USD))
            assertThat(state).isEqualTo(BELOW_MINIMUM)
        }
    }

    @Test
    fun `international retailers should see discounted price on PLP product`() {
        conversionRateRetriever.configureRate(USD, EUR, 0.50)
        conversionRateRetriever.configureRate(EUR, USD, 2.00)

        val brand = testSetupHelper.createBrand()

        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            testerPrices = listOf(
                ProductEvent.TesterPrice(
                    version = 0L,
                    country = USA,
                    countryGroup = null,
                    testerPrice = moneyOf(20_00L, USD),
                ),
            ),
        )
        val productOption = testSetupHelper.createProductOption(
            product.token,
            prices = listOf(
                Price(
                    geoConstraint = EU_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(100_00L, USD),
                    retailPrice = moneyOf(200_00L, USD),
                ),
            ),
            hasTesters = true,
        )
        testSetupHelper.createProductBrandPromo(product.token, brand.token, discountBps = 33_00L)

        val retailerUser = retailerUserTesterFactory.create(country = FRA, currency = EUR)

        // Tester price is in EUR
        retailerUser.addToCart(product, productOption, 6)

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(total).isEqualTo(moneyOf(207_70L, EUR)) // ($100 * 6 + $20) * (1-0.33) * 0.5
            assertThat(availableToShipTotal).isEqualTo(moneyOf(207_70L, EUR))
            assertThat(amountBelowMinimum).isEqualTo(moneyOf(-157_70L, EUR)) // Minimum = 100 USD = 50 EUR
            assertThat(amountOverMaximum).isEqualTo(moneyOf(-4792_30L, EUR)) // Maximum = 100_00 USD = 5000 EUR
        }
    }

    @Test
    // Adapted from `should show the correct earned description` in OpeningOrderDiscountGeneratorTest
    fun `should show the correct earned description for opening order discount`() {
        val brand1 = testSetupHelper.createBrand()
        val product1 = testSetupHelper.publishProduct(brandToken = brand1.token)
        val productOption1 = testSetupHelper.createProductOption(product1.token)

        val retailerUser = retailerUserTesterFactory.create()
        retailerUser.addToCart(product1, productOption1, 20L)

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(promotionalEventDiscountDescription).isNull()
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isNull()
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isNull()
        }

        testSetupHelper.createOffer(
            retailerUser.retailerToken,
            offerName = OPENING_ORDER_DISCOUNT,
            discountBps = 20_00L,
            expireAt = clock.currentDateTime().plusDays(7),
        )

        clock.advance(2, HOURS) // Expire OpeningOrderDiscountEligibilityProvider cache

        with(retailerUser.getCart().brandCarts.single { it.brandToken == brand1.token.id }) {
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isNull()
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription)
                .isEqualTo("20% off at checkout!")
        }

        val brand2 = testSetupHelper.createBrand()
        val product2 = testSetupHelper.publishProduct(brandToken = brand2.token)
        val productOption2 = testSetupHelper.createProductOption(product2.token)
        val cartItem2Token = retailerUser.addToCart(product2, productOption2, 20).singleAddedItemToken()

        with(retailerUser.getCart().brandCarts.single { it.brandToken == brand2.token.id }) {
            assertThat(promotionalEventDiscountDescription).isNull()
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isNull()
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription)
                .isEqualTo("20% off at checkout!")
        }

        testSetupHelper.createBrandPromoCollection(
            brand2.token,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(300_00L, USD),
                    discountBps = 10_00L,
                ),
            ),
        )

        with(retailerUser.getCart().brandCarts.single { it.brandToken == brand2.token.id }) {
            assertThat(promotionalEventDiscountDescription).isNull()
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isEqualTo("Add $100 for 30% off")
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription)
                .isEqualTo("20% off at checkout!")
        }

        // Increase brand2 cart total beyond promo minimum of $300
        retailerUser.updateCart(cartItem2Token, quantity = 35)

        // The opening order discount (20%) should be added on top of the percent discount (10%)
        with(retailerUser.getCart().brandCarts.single { it.brandToken == brand2.token.id }) {
            assertThat(promotionalEventDiscountDescription).isNull()
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isNull()
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isEqualTo("You got 30% off!")
        }

        testSetupHelper.createBrandPromoCollection(
            brand1.token,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(100_00L, USD),
                    discountCents = 10_00L,
                ),
            ),
        )

        // The opening order discount (20%) should be added on top of the amount discount ($10)
        with(retailerUser.getCart().brandCarts.single { it.brandToken == brand1.token.id }) {
            assertThat(promotionalEventDiscountDescription).isNull()
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isNull()
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isEqualTo("You got 20% + $10 off!")
        }
    }

    @Test
    fun `preorder cart items have preorder exclusion tooltip when applied preorder excluding market promo`() {
        val retailerUser = retailerUserTesterFactory.create()

        val brand = testSetupHelper.createBrand()
        val (promotionalEvent, brandPromoCollection) = setupForPreorderExcludingMarketPromo(brand.token)

        assertThat(brandPromoCollection.state).isEqualTo(ACTIVE)
        clock.setNow(promotionalEvent.startAt!!.toDateTime())

        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val price = Price(
            geoConstraint = USA_GEOCONSTRAINT,
            wholesalePrice = moneyOf(20_00L, USD),
            retailPrice = moneyOf(40_00L, USD),
        )
        val firstPreorderableProductOption = testSetupHelper.createProductOption(
            productToken = product.token,
            orderabilityType = PREORDER,
            expectedShipDate = clock.currentDateTime().plusDays(30),
            prices = listOf(price),
        )
        val secondPreorderableProductOption = testSetupHelper.createProductOption(
            productToken = product.token,
            orderabilityType = PREORDER,
            expectedShipDate = clock.currentDateTime().plusDays(30),
            prices = listOf(price),
        )
        val atsProductOption = testSetupHelper.createProductOption(
            productToken = product.token,
            orderabilityType = IMMEDIATE,
            prices = listOf(price),
        )

        retailerUser.addToCart(product, firstPreorderableProductOption)
        retailerUser.addToCart(product, secondPreorderableProductOption)
        retailerUser.addToCart(product, atsProductOption)

        val brandCart = retailerUser.getCart().brandCarts.single()
        val cartItems = brandCart.cartItems.values
        val (preorderCartItems, atsCartItems) = cartItems.partition {
            it.productOptionToken in setOf(firstPreorderableProductOption.token.id, secondPreorderableProductOption.token.id)
        }

        with(brandCart) {
            assertThat(brandPromos)
                .extracting<String> { it.token }
                .containsExactly(brandPromoCollection.brandPromos.single().token.id)
            assertThat(cartItemsTooltips)
                .containsEntry(preorderCartItems[0].token, "Market promo not applied to preorder items")
                .containsEntry(preorderCartItems[1].token, "Market promo not applied to preorder items")
                .doesNotContainKey(atsCartItems.first().token)
        }
    }

    @Test
    fun `preorder cart prepack items have preorder exclusion tooltip when preorder excluding market promo`() {
        val retailerUser = retailerUserTesterFactory.create()

        val brand = testSetupHelper.createBrand()
        val (promotionalEvent, brandPromoCollection) = setupForPreorderExcludingMarketPromo(brand.token)

        assertThat(brandPromoCollection.state).isEqualTo(ACTIVE)
        clock.setNow(promotionalEvent.startAt!!.toDateTime())

        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val price = Price(
            geoConstraint = USA_GEOCONSTRAINT,
            wholesalePrice = moneyOf(20_00L, USD),
            retailPrice = moneyOf(40_00L, USD),
        )
        val firstPreorderableProductOption = testSetupHelper.createProductOption(
            productToken = product.token,
            orderabilityType = PREORDER,
            expectedShipDate = clock.currentDateTime().plusDays(30),
            prices = listOf(price),
            variationFieldsByLocale = mapOf(ENGLISH to VariationFields(styleName = "small", styleGroupName = "size")),
        )
        val secondPreorderableProductOption = testSetupHelper.createProductOption(
            productToken = product.token,
            orderabilityType = PREORDER,
            expectedShipDate = clock.currentDateTime().plusDays(30),
            prices = listOf(price),
            variationFieldsByLocale = mapOf(ENGLISH to VariationFields(styleName = "medium", styleGroupName = "size")),
        )

        val prepack = prePackTestUtils.makePrePackFrom2OptionProduct(
            product,
            firstPreorderableProductOption,
            secondPreorderableProductOption,
        )

        retailerUser.addPrePackToCart(prepack.token)

        val brandCart = retailerUser.getCart().brandCarts.single()
        val cartItems = brandCart.cartItems.values
        val preorderPrepackCartItem = cartItems.single { it.productOptionToken == prepack.token.id }

        with(brandCart) {
            assertThat(brandPromos)
                .extracting<String> { it.token }
                .containsExactly(brandPromoCollection.brandPromos.single().token.id)
            assertThat(cartItemsTooltips)
                .containsEntry(preorderPrepackCartItem.token, "Market promo not applied to preorder items")
        }
    }

    @Test
    fun `preorder cart items do not have preorder exclusion tooltip if preorder excluding promo is not applied`() {
        val retailerUser = retailerUserTesterFactory.create()

        testSetupHelper.createPromotionalEvent()

        val brand = testSetupHelper.createBrand()
        val (_, brandPromoCollection) = setupForPreorderExcludingMarketPromo(brand.token)

        assertThat(brandPromoCollection.state).isEqualTo(ACTIVE)

        clock.setNow(brandPromoCollection.startAt)
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val preorderableProductOption = testSetupHelper.createProductOption(
            productToken = product.token,
            orderabilityType = PREORDER,
            expectedShipDate = clock.currentDateTime().plusDays(30),
            prices = listOf(
                Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(20_00L, USD), // below promo minimum spend requirement
                    retailPrice = moneyOf(40_00L, USD),
                ),
            ),

        )

        retailerUser.addToCart(product, preorderableProductOption)

        assertThat(retailerUser.getCart().brandCarts.single().cartItemsTooltips).isEmpty()
    }

    @Test
    fun `preorder cart items do not have preorder exclusion tooltip if preorder excluding promo is inactive`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val (_, brandPromoCollection) = setupForPreorderExcludingMarketPromo(
            brand.token,
            startAt = clock.currentDateTime().plusDays(10),
        )

        assertThat(brandPromoCollection.state).isEqualTo(PENDING)

        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val preorderableProductOption = testSetupHelper.createProductOption(
            productToken = product.token,
            orderabilityType = PREORDER,
            expectedShipDate = clock.currentDateTime().plusDays(30),
            prices = listOf(
                Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(60_00L, USD),
                    retailPrice = moneyOf(120_00L, USD),
                ),
            ),
        )

        retailerUser.addToCart(product, preorderableProductOption)

        assertThat(retailerUser.getCart().brandCarts.single().cartItemsTooltips).isEmpty()
    }

    @Test
    fun `preorder cart items do not have preorder exclusion tooltip if preorder excluding promo has ended`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val (promotionalEvent, brandPromoCollection) = setupForPreorderExcludingMarketPromo(
            brand.token,
            startAt = clock.currentDateTime(),
            endAt = clock.currentDateTime().plusDays(10),
        )

        assertThat(brandPromoCollection.state).isEqualTo(ACTIVE)

        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val preorderableProductOption = testSetupHelper.createProductOption(
            productToken = product.token,
            orderabilityType = PREORDER,
            expectedShipDate = clock.currentDateTime().plusDays(30),
            prices = listOf(
                Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(20_00L, USD),
                    retailPrice = moneyOf(40_00L, USD),
                ),
            ),
        )

        retailerUser.addToCart(product, preorderableProductOption)

        clock.setNow(promotionalEvent.endAt!!.toDateTime())
        assertThat(retailerUser.getCart().brandCarts.single().cartItemsTooltips).isEmpty()
    }

    @Test
    @RunJobs
    fun `market promo discounting only ATS products does not discount preorders`() {
        val retailerUser = retailerUserTesterFactory.create()

        val brand = brandBuilderProvider.get().build()
        val (promotionalEvent, marketPromoCollection) = setupForPreorderExcludingMarketPromo(
            brand.token,
            startAt = clock.currentDateTime().plusDays(6),
            endAt = clock.currentDateTime().plusDays(10),
            minimumAmount = moneyOf(100_00, USD),
            discountBps = 10_00,
        )

        // move clock to showtime
        clock.setNow(promotionalEvent.startAt!!.toDateTime())
        testSetupHelper.updateBrandPromoCollection(token = marketPromoCollection.token) {
            marketPromoCollection.copy(state = BrandPromoCollection.State.ACTIVE)
        }

        val atsProduct = productBuilderProvider.get().setUnitMultiplier(1L).setPricesByWholesale(60_00L).build(brand)
        val preorderProduct = productBuilderProvider.get()
            .makePreorderable()
            .setUnitMultiplier(1L)
            .setPricesByWholesale(40_00L)
            .build(brand)

        retailerUser.addToCart(atsProduct)
        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(promoDescription?.isForPromotionalEvent).isTrue()
            assertThat(promoDescription?.earnedPromoOrMinimumDescription).isNull()
            assertThat(promoDescription?.actionPromoOrMinimumDescription).isEqualTo("Add $40 for 20% off on ASAP items")
        }

        retailerUser.addToCart(preorderProduct)
        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(promoDescription?.isForPromotionalEvent).isTrue()
            assertThat(promoDescription?.earnedPromoOrMinimumDescription).isEqualTo("You got 20% off on ASAP items!")
            assertThat(promoDescription?.actionPromoOrMinimumDescription).isNull()
            assertThat(brandPromo?.promotionValue?.amountCents).isEqualTo(-12_00L)
        }
    }

    @Test
    @RunJobs
    fun `check promoDescription for market preorder exclusion promo before meeting requirements and after`() {
        val retailerUser = retailerUserTesterFactory.create()

        val brand = brandBuilderProvider.get().build()
        val (promotionalEvent, marketPromoCollection) = setupForPreorderExcludingMarketPromo(
            brand.token,
            startAt = clock.currentDateTime().plusDays(6),
            endAt = clock.currentDateTime().plusDays(10),
            minimumAmount = moneyOf(100_00, USD),
            discountBps = 10_00,
            freeShipping = true,
        )

        // move clock to showtime
        clock.setNow(promotionalEvent.startAt!!.toDateTime())
        testSetupHelper.updateBrandPromoCollection(token = marketPromoCollection.token) {
            marketPromoCollection.copy(state = BrandPromoCollection.State.ACTIVE)
        }

        val preorderProduct = productBuilderProvider.get()
            .makePreorderable()
            .setUnitMultiplier(1L)
            .setPricesByWholesale(40_00L)
            .build(brand)

        retailerUser.addToCart(preorderProduct)
        with(retailerUser.getCart().brandCarts.single().promoDescription!!) {
            assertThat(isForPromotionalEvent).isTrue()
            assertThat(earnedPromoOrMinimumDescription).isNull()
            assertThat(actionPromoOrMinimumDescription).isEqualTo("Add $60 for 20% off & free shipping on ASAP items")
        }

        retailerUser.addToCart(preorderProduct, cases = 3L)
        with(retailerUser.getCart().brandCarts.single().promoDescription!!) {
            assertThat(isForPromotionalEvent).isTrue()
            assertThat(earnedPromoOrMinimumDescription).isEqualTo("You got 20% off & free shipping on ASAP items!")
            assertThat(actionPromoOrMinimumDescription).isNull()
        }
    }

    @Test
    @RunJobs
    fun `check promoDescription for market preorder exclusion promo with mulitple tiers before meeting requirements and after`() {
        val retailerUser = retailerUserTesterFactory.create()

        val brand = brandBuilderProvider.get().build()
        testSetupHelper.createPromotionalEvent(startAt = clock.currentDateTime())
        testSetupHelper.setupFeaturedEventPercentageDiscountMatching()

        testSetupHelper.createMarketPromoCollection(
            brandToken = brand.token,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(50_00L, USD),
                    discountBps = 10_00L,
                    freeShipping = false,
                ),
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(100_00L, USD),
                    discountBps = 20_00L,
                    freeShipping = true,
                ),
            ),
            productShipAvailability = ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED,
        )

        val preorderProduct = productBuilderProvider.get()
            .makePreorderable()
            .setUnitMultiplier(1L)
            .setPricesByWholesale(40_00L)
            .build(brand)

        retailerUser.addToCart(preorderProduct)
        with(retailerUser.getCart().brandCarts.single().promoDescription!!) {
            assertThat(isForPromotionalEvent).isTrue()
            assertThat(earnedPromoOrMinimumDescription).isNull()
            assertThat(actionPromoOrMinimumDescription).isEqualTo("Add $10 for 20% off on ASAP items")
        }

        retailerUser.addToCart(preorderProduct, cases = 2L)
        with(retailerUser.getCart().brandCarts.single().promoDescription!!) {
            assertThat(isForPromotionalEvent).isTrue()
            assertThat(earnedPromoOrMinimumDescription).isEqualTo("You got 20% off on ASAP items!")
            assertThat(actionPromoOrMinimumDescription).isEqualTo("Add $20 for 30% off & free shipping on ASAP items")
        }

        retailerUser.addToCart(preorderProduct, cases = 3L)
        with(retailerUser.getCart().brandCarts.single().promoDescription!!) {
            assertThat(isForPromotionalEvent).isTrue()
            assertThat(earnedPromoOrMinimumDescription).isEqualTo("You got 30% off & free shipping on ASAP items!")
            assertThat(actionPromoOrMinimumDescription).isNull()
        }
    }

    private fun setupForPreorderExcludingMarketPromo(
        brandToken: Token<BRAND>,
        startAt: DateTime = clock.currentDateTime(),
        endAt: DateTime = startAt.plusDays(1),
        minimumAmount: FaireMoney = moneyOf(50_00L, USD),
        discountBps: Long = 10_00L,
        freeShipping: Boolean = false,
    ): Pair<CurrentPromotionalEventResponse, BrandPromoCollectionEvent> {
        val promotionalEvent = testSetupHelper.createPromotionalEvent(startAt = startAt, endAt = endAt)
        testSetupHelper.setupFeaturedEventPercentageDiscountMatching()

        val brandPromoCollection = testSetupHelper.createMarketPromoCollection(
            brandToken = brandToken,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = minimumAmount,
                    discountBps = discountBps,
                    freeShipping = freeShipping,
                ),
            ),
            productShipAvailability = ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED,
        )

        return promotionalEvent to brandPromoCollection
    }
}
