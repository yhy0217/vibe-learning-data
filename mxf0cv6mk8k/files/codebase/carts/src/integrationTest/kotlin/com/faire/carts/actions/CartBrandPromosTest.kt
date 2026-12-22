package com.faire.carts.actions

import com.faire.address.Country.CAN
import com.faire.address.Country.FRA
import com.faire.address.GeoConstraints.CAN_GEOCONSTRAINT
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.address.RetailerRegions.USA_RETAILER_REGION
import com.faire.brand.promos.BrandPromoCollectionEvent
import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brands.BrandEvent
import com.faire.carts.CoreCartSetting.ENABLE_ON_SALE_CART_PRIORITIZATION_261202
import com.faire.carts.PrePackTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getSingleCartItem
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.singleAddedItemToken
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToEUR
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.StringTranslator
import com.faire.money.FakeConversionRateRetriever
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.common.PromotionalEventType.FAIRE_MARKET_JULY_2025
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ONLY_IMMEDIATE_PRODUCTS
import com.faire.proto.data.BrandPromoCollection.RetailerAudience.EXISTING_RETAILERS
import com.faire.proto.data.CountryGroup.EUROPEAN_UNION
import com.faire.proto.data.Offer.DiscountBenefitLevel.ORDER
import com.faire.proto.data.Offer.RetailerOfferName.PERSONALIZED_FIRST_ORDER_INCENTIVE_V1_50_PERCENT
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType
import com.faire.proto.settings.PromotionalDiscountMatchingCap
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@Suppress("LargeClass")
@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartBrandPromosTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var prePackTestUtils: PrePackTestUtils

    @Inject
    private lateinit var conversionRateRetriever: FakeConversionRateRetriever

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var nextOrActivePromotionalEventFetcher: NextOrActivePromotionalEventFetcher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brand: BrandEvent
    private lateinit var brandPromoCollection: BrandPromoCollectionEvent
    private lateinit var product: ProductEvent
    private lateinit var productOption: ProductOptionEvent
    private lateinit var cheapProduct: ProductEvent
    private lateinit var cheapProductOption: ProductOptionEvent

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLE_ON_SALE_CART_PRIORITIZATION_261202, false)
        conversionRateRetriever.configureRate(USD, EUR, 0.8)
        conversionRateRetriever.configureRate(EUR, USD, 1.25)

        brand = testSetupHelper.createBrand()
        retailerUser = retailerUserTesterFactory.create()

        val productPair = createProductAndOption(brand.token, wholesalePriceCents = 75_00L)
        product = productPair.first
        productOption = productPair.second

        val cheapPair = createProductAndOption(brand.token, wholesalePriceCents = 5_00L)
        cheapProduct = cheapPair.first
        cheapProductOption = cheapPair.second

        brandPromoCollection = testSetupHelper.createBrandPromoCollection(
            brandToken = brand.token,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(200_00L, USD),
                    discountBps = 20_00L,
                    freeShipping = true,
                ),
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(150_00L, USD),
                    discountCents = 10_00L,
                    freeShipping = true,
                ),
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(100_00L, USD),
                    discountCents = 5_00L,
                ),
            ),
        )
    }

    @Test
    fun `currency in brand promo descriptions is correctly localized`() {
        testSetupHelper.updateBrandPromoCollection(brandPromoCollection.token) { event ->
            event.copy(
                brandPromos = listOf(
                    testSetupHelper.createBrandPromo(
                        minimumAmount = moneyOf(200_00L, USD),
                        discountBps = 20_00L,
                        freeShipping = true,
                        countryGroups = setOf(EUROPEAN_UNION),
                    ),
                    testSetupHelper.createBrandPromo(
                        minimumAmount = moneyOf(150_00L, USD),
                        discountCents = 10_00L,
                        freeShipping = true,
                        countryGroups = setOf(EUROPEAN_UNION),
                    ),
                ),
            )
        }

        val productOption = testSetupHelper.createProductOption(
            product.token,
            prices = listOf(
                ProductOption.Price(
                    wholesalePrice = moneyOf(150_25L, USD),
                    retailPrice = moneyOf(300_50L, USD),
                    geoConstraint = USA_GEOCONSTRAINT,
                ),
            ),
        )

        val frRetailer = retailerUserTesterFactory.create(country = FRA, localeKey = FRENCH, currency = EUR)

        frRetailer.addToCart(product, productOption)
        val brandCart = frRetailer.getCart().brandCarts.single()

        with(brandCart.promoDescription!!) {
            stringTranslator.localized(FRENCH) {
                assertThat(actionPromoOrMinimumDescription).isEqualTo(
                    get("cart.promos.percent_off.unearned.v3", "39,80${Typography.nbsp}€", 20.0),
                )
                assertThat(earnedPromoOrMinimumDescription).isEqualTo(
                    get("cart.promos.amount_off_free_shipping", "8${Typography.nbsp}€"),
                )
                assertThat(promoDiscountDescription).isNull()
            }
        }

        // Only the applied promo ($10 off) appears in brandPromos. The min amount is converted $150 -> 120€.
        assertThat(brandCart.brandPromos.single().minimumAmount).isEqualToEUR(120_00)
    }

    @Test
    fun `brand promo description based on cart total`() {
        val cart = retailerUser.addToCart(cheapProduct, cheapProductOption)
        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isEqualTo("Add $95 for $5 off")
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isNull()
            assertThat(promoDescription!!.promoDiscountDescription).isNull()
            assertThat(promoDescription!!.isForPromotionalEvent).isFalse()
            assertThat(brandPromos).isNullOrEmpty()
        }

        retailerUser.removeFromCart(cart.singleAddedItemToken())

        val updatedCart = retailerUser.addToCart(product, productOption)

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isEqualTo("Add $25 for $5 off")
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isNull()
            assertThat(promoDescription!!.promoDiscountDescription).isNull()
            assertThat(promoDescription!!.isForPromotionalEvent).isFalse()
            assertThat(brandPromos).isEmpty()
        }

        retailerUser.updateCart(updatedCart.singleAddedItemToken(), quantity = 2L)

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isEqualTo("Add $50 for 20% off")
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isEqualTo("You got $10 off & free shipping!")
            assertThat(promoDescription!!.promoDiscountDescription).isNull()
            assertThat(promoDescription!!.isForPromotionalEvent).isFalse()
            assertThat(brandPromos).hasSize(1)
        }

        retailerUser.updateCart(updatedCart.singleAddedItemToken(), quantity = 3L)

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isNull()
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isEqualTo("You got 20% off & free shipping!")
            assertThat(promoDescription!!.promoDiscountDescription).isNull()
            assertThat(promoDescription!!.isForPromotionalEvent).isFalse()
            assertThat(brandPromos).hasSize(1)
        }
    }

    @Test
    fun `brand minimum description for cart items from multiple brands`() {
        val brand2 = testSetupHelper.createBrand()
        testSetupHelper.createBrandPromoCollection(
            brandToken = brand2.token,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(200_00L, USD),
                    discountBps = 20_00L,
                    freeShipping = true,
                ),
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(150_00L, USD),
                    discountCents = 10_00L,
                    freeShipping = true,
                ),
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(100_00L, USD),
                    discountCents = 5_00L,
                ),
            ),
        )

        val product2 = testSetupHelper.publishProduct(brandToken = brand2.token)
        val productOption2 = testSetupHelper.createProductOption(
            product2.token,
            prices = listOf(
                ProductOption.Price(
                    wholesalePrice = moneyOf(75_00L, USD),
                    retailPrice = moneyOf(150_00L, USD),
                    geoConstraint = USA_GEOCONSTRAINT,
                ),
            ),
        )

        retailerUser.addToCart(cheapProduct, cheapProductOption)
        retailerUser.addToCart(product2, productOption2)

        val brandCarts = retailerUser.getCart().brandCarts

        with(brandCarts.single { it.brandToken == brand.token.id }) {
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isEqualTo("Add $95 for $5 off")
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isNull()
            assertThat(promoDescription!!.promoDiscountDescription).isNull()
            assertThat(promoDescription!!.isForPromotionalEvent).isFalse()
            assertThat(brandPromos).isEmpty()
        }

        with(brandCarts.single { it.brandToken == brand2.token.id }) {
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isEqualTo("Add $25 for $5 off")
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isNull()
            assertThat(promoDescription!!.promoDiscountDescription).isNull()
            assertThat(promoDescription!!.isForPromotionalEvent).isFalse()
            assertThat(brandPromos).isEmpty()
        }
    }

    @Test
    fun `brand promo description for ats only promo`() {
        testSetupHelper.updateBrandPromoCollection(brandPromoCollection.token) { event ->
            event.copy(productShipAvailability = ONLY_IMMEDIATE_PRODUCTS)
        }

        val preorderProduct = testSetupHelper.publishProduct(brandToken = brand.token, preorderable = true)
        val preorderProductOption = testSetupHelper.createProductOption(
            preorderProduct.token,
            orderabilityType = PREORDER,
            prices = listOf(
                ProductOption.Price(
                    wholesalePrice = moneyOf(90_00L, USD),
                    retailPrice = moneyOf(180_00L, USD),
                    geoConstraint = USA_GEOCONSTRAINT,
                ),
            ),
        )

        val preorderItemToken = retailerUser.addToCart(preorderProduct, preorderProductOption).singleAddedItemToken()
        val cheapItemToken = retailerUser.addToCart(cheapProduct, cheapProductOption).singleAddedItemToken()

        // $5 ATS + $90 preorder in cart
        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isEqualTo("Add $95 for $5 off on ASAP items")
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isNull()
            assertThat(promoDescription!!.promoDiscountDescription).isNull()
            assertThat(promoDescription!!.isForPromotionalEvent).isFalse()
            assertThat(brandPromos).isEmpty()
        }

        val cartItemToken = retailerUser.addToCart(product, productOption).singleAddedItemToken()

        retailerUser.removeFromCart(cheapItemToken)

        // $75 ATS + $90 preorder in cart
        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isEqualTo("Add $25 for $5 off on ASAP items")
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isNull()
            assertThat(promoDescription!!.promoDiscountDescription).isNull()
            assertThat(brandPromos).isEmpty()
        }

        retailerUser.removeFromCart(preorderItemToken)
        retailerUser.updateCart(cartItemToken, quantity = 2L)

        // $150 ATS in cart
        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isEqualTo("Add $50 for 20% off on ASAP items")
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isEqualTo("You got $10 off & free shipping on ASAP items!")
            assertThat(promoDescription!!.promoDiscountDescription).isNull()
            assertThat(brandPromos).hasSize(1)
        }

        retailerUser.updateCart(cartItemToken, quantity = 3L)

        // $225 ATS in cart
        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isNull()
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isEqualTo("You got 20% off & free shipping on ASAP items!")
            assertThat(promoDescription!!.promoDiscountDescription).isNull()
            assertThat(promoDescription!!.isForPromotionalEvent).isFalse()
            assertThat(brandPromos).hasSize(1)
        }
    }

    @Test
    fun `brand promo description for all products promo`() {
        val preorderProduct = testSetupHelper.publishProduct(brandToken = brand.token, preorderable = true)
        val preorderProductOption = testSetupHelper.createProductOption(
            product.token,
            orderabilityType = PREORDER,
            prices = listOf(
                ProductOption.Price(
                    wholesalePrice = moneyOf(90_00L, USD),
                    retailPrice = moneyOf(180_00L, USD),
                    geoConstraint = USA_GEOCONSTRAINT,
                ),
            ),
        )

        val cheapItemToken = retailerUser.addToCart(cheapProduct, cheapProductOption).singleAddedItemToken()
        retailerUser.addToCart(preorderProduct, preorderProductOption)

        // $5 ATS + $90 preorder in cart
        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isEqualTo("Add $5 for $5 off")
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isNull()
            assertThat(promoDescription!!.promoDiscountDescription).isNull()
            assertThat(promoDescription!!.isForPromotionalEvent).isFalse()
            assertThat(brandPromos).isEmpty()
        }

        retailerUser.removeFromCart(cheapItemToken)

        retailerUser.addToCart(product, productOption)

        // $75 ATS + $90 preorder in cart
        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isEqualTo("Add $35 for 20% off")
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isEqualTo("You got $10 off & free shipping!")
            assertThat(promoDescription!!.promoDiscountDescription).isNull()
            assertThat(promoDescription!!.isForPromotionalEvent).isFalse()
            assertThat(brandPromos).hasSize(1)
        }

        retailerUser.removeFromCart(cheapItemToken)

        retailerUser.addToCart(product, productOption)

        // $75 ATS + $90 preorder in cart
        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isEqualTo("Add $35 for 20% off")
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isEqualTo("You got $10 off & free shipping!")
            assertThat(promoDescription!!.promoDiscountDescription).isNull()
            assertThat(promoDescription!!.isForPromotionalEvent).isFalse()
            assertThat(brandPromos).hasSize(1)
        }

        retailerUser.addToCart(product, productOption, quantity = 10L)
        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isNull()
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isEqualTo("You got 20% off & free shipping!")
            assertThat(promoDescription!!.promoDiscountDescription).isNull()
        }
    }

    @Test
    fun `brand promo description based on cart total during Faire Market`() {
        testSetupHelper.createPromotionalEvent(FAIRE_MARKET_JULY_2025, startAt = clock.currentDateTime())
        testSetupHelper.createPromotionalDiscountMatchingCap(
            promotionalEventType = FAIRE_MARKET_JULY_2025,
            configurationType = PromotionalDiscountMatchingCap.ConfigurationType.PERCENTAGE_MATCH,
            discountMatchCapBps = 10_00L,
        )

        val fwm2021 = nextOrActivePromotionalEventFetcher.getByType(FAIRE_MARKET_JULY_2025).promotionalEvent!!

        testSetupHelper.updateBrandPromoCollection(brandPromoCollection.token) { event ->
            event.copy(
                code = "my_promo",
                startAt = fwm2021.insiderEarlyAccessStartAt!!,
                endAt = fwm2021.endAt,
                brandPromos = listOf(
                    testSetupHelper.createBrandPromo(
                        minimumAmount = moneyOf(200_00L, USD),
                        discountBps = 10_00L,
                        freeShipping = true,
                    ),
                    testSetupHelper.createBrandPromo(
                        minimumAmount = moneyOf(100_00L, USD),
                        discountBps = 5_00L,
                    ),
                ),
                promotionalEventType = FAIRE_MARKET_JULY_2025,
            )
        }

        val cart = retailerUser.addToCart(cheapProduct, cheapProductOption)
        // $5 in cart
        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isEqualTo("Add $95 for 10% off")
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isNull()
            assertThat(promoDescription!!.promoDiscountDescription).isNull()
            assertThat(promoDescription!!.isForPromotionalEvent).isTrue()
            assertThat(brandPromos).isEmpty()
        }

        retailerUser.removeFromCart(cart.getSingleCartItem().token!!.toToken())
        val updatedCart = retailerUser.addToCart(product, productOption)
        val cartItemToken = updatedCart.singleAddedItemToken()
        // $75 in cart
        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isEqualTo("Add $25 for 10% off")
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isNull()
            assertThat(promoDescription!!.promoDiscountDescription).isNull()
            assertThat(promoDescription!!.isForPromotionalEvent).isTrue()
            assertThat(brandPromos).isEmpty()
        }

        retailerUser.updateCart(cartItemToken, quantity = 2L)

        // $150 in cart
        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isEqualTo("Add $50 for 20% off & free shipping")
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isEqualTo("You got 10% off!")
            assertThat(promoDescription!!.promoDiscountDescription).isNull()
            assertThat(promoDescription!!.isForPromotionalEvent).isTrue()
            val brandPromo = brandPromos.single()
            assertThat(brandPromo.freeShipping).isFalse()
            assertThat(brandPromo.minimumAmount).isEqualTo(moneyOf(100_00L, USD))
            assertThat(brandPromo.code).isEqualTo("my_promo")
        }

        retailerUser.updateCart(cartItemToken, quantity = 3L)

        // $225 in cart
        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isNull()
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isEqualTo("You got 20% off & free shipping!")
            assertThat(promoDescription!!.promoDiscountDescription).isNull()
            assertThat(promoDescription!!.isForPromotionalEvent).isTrue()
            val brandPromo = brandPromos.single()
            assertThat(brandPromo.freeShipping).isTrue()
            assertThat(brandPromo.minimumAmount).isEqualTo(moneyOf(200_00L, USD))
            assertThat(brandPromo.code).isEqualTo("my_promo")
            assertThat(brandPromo.discountBps).isEqualTo(20_00L)
            assertThat(brandPromo.discountAmount).isNull()
            assertThat(brandPromo.promotionValue).isEqualToUSD(-45_00L)
        }

        // After Faire Market
        clock.setNow(fwm2021.endAt.plusDays(1))

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isNull()
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isNull()
            assertThat(promoDescription!!.promoDiscountDescription).isNull()
            assertThat(promoDescription!!.isForPromotionalEvent).isFalse()
            assertThat(brandPromos).isEmpty()
        }
    }

    @Test
    // Functionality relevant to carts copied from `retailer cannot get promoMessages from brand with PLP product`
    fun `product level promotion in cart`() {
        testSetupHelper.updateBrand(brand.token) { event ->
            event.copy(
                minimums = listOf(
                    Brand.Minimum(
                        firstOrderMinimum = moneyOf(2_00L, USD),
                        retailerRegion = USA_RETAILER_REGION,
                    ),
                ),
            )
        }
        val (promoProduct, promoProductOption) = createProductAndOption(brand.token, wholesalePriceCents = 100_00L)
        testSetupHelper.createProductBrandPromo(promoProduct.token, brand.token, discountBps = 33_00L)

        retailerUser.addToCart(promoProduct, promoProductOption, quantity = 3L)

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(total).isEqualTo(moneyOf(201_00L, USD)) // 100 * 0.67 * 3
            assertThat(availableToShipTotal).isEqualTo(moneyOf(201_00L, USD))
            assertThat(amountBelowMinimum).isEqualTo(moneyOf(-199_00L, USD)) // 201 - 2 = 199
            assertThat(amountOverMaximum).isEqualTo(moneyOf(-979_900L, USD)) // 201 does not exceed 1000
        }
    }

    @Test
    fun `product level promotion expired is removed from cart`() {
        val (promoProduct, promoProductOption) = createProductAndOption(brand.token, wholesalePriceCents = 100_00L)
        testSetupHelper.createProductBrandPromo(
            productToken = promoProduct.token,
            brandToken = brand.token,
            discountBps = 10_00L,
            endAt = clock.currentDateTime().plusDays(1),
        )
        retailerUser.addToCart(promoProduct, promoProductOption, quantity = 3L)

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(total).isEqualTo(moneyOf(270_00L, USD)) // 100 * 3 * 0.9
            assertThat(availableToShipTotal).isEqualTo(moneyOf(270_00L, USD))
        }

        clock.advance(2, TimeUnit.DAYS)
        // PLP expired
        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(total).isEqualTo(moneyOf(300_00L, USD)) // 100 * 3
            assertThat(availableToShipTotal).isEqualTo(moneyOf(300_00L, USD))
        }
    }

    @Test
    fun `amount below minimum is based on discounted value`() {
        testSetupHelper.updateBrand(brand.token) { event ->
            event.copy(
                minimums = listOf(
                    Brand.Minimum(
                        firstOrderMinimum = moneyOf(9_50L, USD),
                        retailerRegion = USA_RETAILER_REGION,
                    ),
                ),
            )
        }
        testSetupHelper.createProductBrandPromo(
            productToken = cheapProduct.token,
            brandToken = brand.token,
            discountBps = 10_00L,
        )
        retailerUser.addToCart(cheapProduct, cheapProductOption, quantity = 2L)

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(total).isEqualTo(moneyOf(9_00L, USD)) // 5 * 2 * 0.9
            assertThat(state).isEqualTo(BrandCartV2.State.BELOW_MINIMUM)
        }

        retailerUser.addToCart(cheapProduct, cheapProductOption, quantity = 3L)
        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(total).isEqualTo(moneyOf(13_50L, USD)) // 5 * 3 * 0.9
            assertThat(state).isEqualTo(BrandCartV2.State.READY_FOR_CHECKOUT)
        }
    }

    @Test
    fun `ineligible brand promos are filtered out in cart`() {
        testSetupHelper.updateBrandPromoCollection(brandPromoCollection.token) { event ->
            event.copy(
                retailerAudience = EXISTING_RETAILERS,
                brandPromos = listOf(
                    testSetupHelper.createBrandPromo(
                        minimumAmount = moneyOf(100_00L, USD),
                        discountCents = 10_00L,
                    ),
                ),
            )
        }

        val cart = retailerUser.addToCart(product, productOption)

        // No promo due to ineligible retailer audience
        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isNull()
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isNull()
            assertThat(promoDescription!!.isForPromotionalEvent).isFalse()
            assertThat(brandPromos).isEmpty()
        }

        testSetupHelper.createBrandOrder(retailerUser.retailerToken, brand.token)

        // Promotion becomes available because retailer has already placed an order with the brand
        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isEqualTo("Add $25 for $10 off")
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isNull()
            assertThat(promoDescription!!.promoDiscountDescription).isNull()
            assertThat(brandPromos).isEmpty()
        }

        retailerUser.updateCart(cart.singleAddedItemToken(), quantity = 2L)

        // Earned promotion
        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isNull()
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isEqualTo("You got $10 off!")
            assertThat(promoDescription!!.promoDiscountDescription).isNull()
            assertThat(brandPromos.single().minimumAmount).isEqualTo(moneyOf(100_00L, USD))
        }
    }

    @Test
    fun `retailers can see highest eligible promo tier in cart from multiple brands`() {
        val brand1 = testSetupHelper.createBrand()
        testSetupHelper.createBrandPromoCollection(
            brand1.token,
            code = "BRAND",
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(150_00L, USD),
                    discountBps = 15_00L,
                ),
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(100_00L, USD),
                    discountCents = 10_00L,
                ),
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(50_00L, USD),
                    discountCents = 5_00L,
                ),
            ),
        )

        val brand2 = testSetupHelper.createBrand()
        testSetupHelper.createBrandPromoCollection(
            brand2.token,
            code = "OTHER_BRAND",
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(200_00L, USD),
                    discountCents = 35_00L,
                ),
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(160_00L, USD),
                    discountCents = 25_00L,
                ),
            ),
        )

        val (product1, productOption1) = createProductAndOption(brand1.token, wholesalePriceCents = 120_00L)
        val (product2, productOption2) = createProductAndOption(brand2.token, wholesalePriceCents = 200_00L)

        retailerUser.addToCart(product1, productOption1)
        retailerUser.addToCart(product2, productOption2)

        val brandCarts = retailerUser.getCart().brandCarts

        with(brandCarts.single { it.brandToken == brand1.token.id }.brandPromos.single()) {
            assertThat(code).isEqualTo("BRAND")
            assertThat(minimumAmount).isEqualTo(moneyOf(100_00L, USD))
            assertThat(discountAmount).isEqualTo(moneyOf(10_00L, USD))
        }

        with(brandCarts.single { it.brandToken == brand2.token.id }.brandPromos.single()) {
            assertThat(code).isEqualTo("OTHER_BRAND")
            assertThat(minimumAmount).isEqualTo(moneyOf(200_00L, USD))
            assertThat(discountAmount).isEqualTo(moneyOf(35_00L, USD))
        }
    }

    @Test
    fun `ONLY_IMMEDIATE_PRODUCTS promo in cart`() {
        val (atsProduct1, atsProductOption1) = createProductAndOption(brand.token, wholesalePriceCents = 30_00L)
        val (atsProduct2, atsProductOption2) = createProductAndOption(brand.token, wholesalePriceCents = 40_00L)
        val (preorderProduct1, preorderProductOption1) = createProductAndOption(
            brand.token,
            wholesalePriceCents = 70_00L,
            preorderable = true,
        )
        val (preorderProduct2, preorderProductOption2) = createProductAndOption(
            brand.token,
            wholesalePriceCents = 90_00L,
            preorderable = true,
        )

        testSetupHelper.updateBrandPromoCollection(brandPromoCollection.token) { event ->
            event.copy(
                productShipAvailability = ONLY_IMMEDIATE_PRODUCTS,
                brandPromos = listOf(
                    testSetupHelper.createBrandPromo(
                        minimumAmount = moneyOf(37_00L, USD),
                        discountCents = 9_00L,
                    ),
                    testSetupHelper.createBrandPromo(
                        minimumAmount = moneyOf(66_00L, USD),
                        discountCents = 12_00L,
                    ),
                    testSetupHelper.createBrandPromo(
                        minimumAmount = moneyOf(123_00L, USD),
                        discountCents = 16_00L,
                    ),
                ),
            )
        }

        val atsItemToken1 = retailerUser.addToCart(atsProduct1, atsProductOption1).singleAddedItemToken()
        val updatedCart = retailerUser.addToCart(preorderProduct1, preorderProductOption1)

        assertThat(updatedCart.brandCarts.single().brandPromos).isEmpty()
        assertThat(retailerUser.getCart().brandCarts.single().brandPromos).isEmpty()

        retailerUser.removeFromCart(atsItemToken1)

        retailerUser.addToCart(atsProduct2, atsProductOption2)

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isEqualTo("You got $9 off on ASAP items!")
            assertThat(promoDescription!!.isForPromotionalEvent).isFalse()
            assertThat(brandPromos.single().discountAmount).isEqualTo(moneyOf(9_00L, USD))
            assertThat(brandPromos.single().promotionValue).isEqualTo(moneyOf(-9_00L, USD))
        }

        retailerUser.updateCart(atsItemToken1, quantity = 1L)

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isEqualTo("You got $12 off on ASAP items!")
            assertThat(promoDescription!!.isForPromotionalEvent).isFalse()
            assertThat(brandPromos.single().discountAmount).isEqualTo(moneyOf(12_00L, USD))
            assertThat(brandPromos.single().promotionValue).isEqualTo(moneyOf(-12_00L, USD))
        }

        retailerUser.addToCart(preorderProduct2, preorderProductOption2)

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isEqualTo("You got $12 off on ASAP items!")
            assertThat(promoDescription!!.isForPromotionalEvent).isFalse()
            assertThat(brandPromos.single().discountAmount).isEqualTo(moneyOf(12_00L, USD))
            assertThat(brandPromos.single().promotionValue).isEqualTo(moneyOf(-12_00L, USD))
        }
    }

    @Test
    fun `ALL_PRODUCTS promo in cart`() {
        val (atsProduct, atsProductOption) = createProductAndOption(brand.token, wholesalePriceCents = 50_00L)
        val (preorderProduct, preorderProductOption) = createProductAndOption(
            brand.token,
            wholesalePriceCents = 100_00L,
            preorderable = true,
        )

        testSetupHelper.updateBrandPromoCollection(brandPromoCollection.token) { event ->
            event.copy(
                brandPromos = listOf(
                    testSetupHelper.createBrandPromo(
                        minimumAmount = moneyOf(37_00L, USD),
                        discountCents = 5_00L,
                    ),
                    testSetupHelper.createBrandPromo(
                        minimumAmount = moneyOf(96_00L, USD),
                        discountBps = 8_00L,
                    ),
                    testSetupHelper.createBrandPromo(
                        minimumAmount = moneyOf(140_00L, USD),
                        discountCents = 15_00L,
                    ),
                ),
            )
        }

        val cart = retailerUser.addToCart(atsProduct, atsProductOption)

        with(retailerUser.getCart().brandCarts.single().brandPromos.single()) {
            assertThat(minimumAmount).isEqualTo(moneyOf(37_00L, USD))
            assertThat(discountAmount).isEqualTo(moneyOf(5_00L, USD))
            assertThat(promotionValue).isEqualTo(moneyOf(-5_00L, USD))
        }

        retailerUser.removeFromCart(cart.singleAddedItemToken())

        retailerUser.addToCart(preorderProduct, preorderProductOption)

        with(retailerUser.getCart().brandCarts.single().brandPromos.single()) {
            assertThat(minimumAmount).isEqualTo(moneyOf(96_00L, USD))
            assertThat(discountBps).isEqualTo(8_00L)
            assertThat(discountAmount).isNull()
            assertThat(promotionValue).isEqualTo(moneyOf(-8_00L, USD)) // $100 * 8%
        }

        retailerUser.addToCart(atsProduct, atsProductOption)

        with(retailerUser.getCart().brandCarts.single().brandPromos.single()) {
            assertThat(minimumAmount).isEqualTo(moneyOf(140_00L, USD))
            assertThat(discountAmount).isEqualTo(moneyOf(15_00L, USD))
            assertThat(promotionValue).isEqualTo(moneyOf(-15_00L, USD))
        }
    }

    @Test
    fun `ONLY_IMMEDIATE_PRODUCTS respects minimum correctly`() {
        val (atsProduct, atsProductOption) = createProductAndOption(brand.token, wholesalePriceCents = 50_00L)
        val (preorderProduct, preorderProductOption) = createProductAndOption(
            brand.token,
            wholesalePriceCents = 50_00L,
            preorderable = true,
        )

        testSetupHelper.updateBrandPromoCollection(brandPromoCollection.token) { event ->
            event.copy(
                productShipAvailability = ONLY_IMMEDIATE_PRODUCTS,
                brandPromos = listOf(
                    testSetupHelper.createBrandPromo(
                        minimumAmount = moneyOf(60_00L, USD),
                        discountCents = 5_00L,
                    ),
                    testSetupHelper.createBrandPromo(
                        minimumAmount = moneyOf(110_00L, USD),
                        discountCents = 8_00L,
                    ),
                ),
            )
        }

        val atsItemToken = retailerUser.addToCart(atsProduct, atsProductOption).singleAddedItemToken()
        val preorderItemToken = retailerUser.addToCart(preorderProduct, preorderProductOption).singleAddedItemToken()

        // $100 total but only $50 ATS
        assertThat(retailerUser.getCart().brandCarts.single().brandPromos).isEmpty()

        retailerUser.updateCart(preorderItemToken, quantity = 3L)
        assertThat(retailerUser.getCart().brandCarts.single().brandPromos).isEmpty()

        retailerUser.updateCart(atsItemToken, quantity = 2L)

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(cartItems.values.single { it.productToken == atsProduct.token.id }.quantity).isEqualTo(2L)
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isEqualTo("Add $10 for $8 off on ASAP items")
            assertThat(promoDescription!!.promoDiscountDescription).isNull()
            assertThat(promoDescription!!.isForPromotionalEvent).isFalse()
        }

        retailerUser.updateCart(atsItemToken, quantity = 3L)

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(cartItems.values.single { it.productToken == atsProduct.token.id }.quantity).isEqualTo(3L)
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isEqualTo("You got $8 off on ASAP items!")
            assertThat(promoDescription!!.isForPromotionalEvent).isFalse()
        }
    }

    @Test
    fun `brand promotions with multiple brands in cart`() {
        val (atsProduct, atsProductOption) = createProductAndOption(brand.token, wholesalePriceCents = 50_00L)
        val (preorderProduct, preorderProductOption) = createProductAndOption(
            brand.token,
            wholesalePriceCents = 100_00L,
            preorderable = true,
        )
        testSetupHelper.updateBrandPromoCollection(brandPromoCollection.token) { event ->
            event.copy(
                brandPromos = listOf(
                    testSetupHelper.createBrandPromo(
                        minimumAmount = moneyOf(140_00L, USD),
                        discountCents = 15_00L,
                    ),
                ),
            )
        }

        val brand2 = testSetupHelper.createBrand()
        val (atsProduct2, atsProductOption2) = createProductAndOption(brand2.token, wholesalePriceCents = 50_00L)
        val (preorderProduct2, preorderProductOption2) = createProductAndOption(
            brand2.token,
            wholesalePriceCents = 100_00L,
            preorderable = true,
        )
        testSetupHelper.createBrandPromoCollection(
            brand2.token,
            productShipAvailability = ONLY_IMMEDIATE_PRODUCTS,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(37_00L, USD),
                    discountCents = 5_00L,
                ),
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(96_00L, USD),
                    discountCents = 8_00L,
                ),
            ),
        )

        val brand3 = testSetupHelper.createBrand()
        val (atsProduct3, atsProductOption3) = createProductAndOption(brand3.token, wholesalePriceCents = 50_00L)
        testSetupHelper.createBrandPromoCollection(
            brand3.token,
            productShipAvailability = ONLY_IMMEDIATE_PRODUCTS,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(200_00L, USD),
                    discountCents = 5_00L,
                ),
            ),
        )

        retailerUser.addToCart(atsProduct, atsProductOption)
        retailerUser.addToCart(atsProduct2, atsProductOption2)
        retailerUser.addToCart(atsProduct3, atsProductOption3)
        retailerUser.addToCart(preorderProduct, preorderProductOption)
        retailerUser.addToCart(preorderProduct2, preorderProductOption2)

        val brandCarts = retailerUser.getCart().brandCarts
        with(brandCarts.single { it.brandToken == brand.token.id }.brandPromos.single()) {
            assertThat(minimumAmount).isEqualTo(moneyOf(140_00L, USD))
            assertThat(discountAmount).isEqualTo(moneyOf(15_00L, USD))
            assertThat(promotionValue).isEqualTo(moneyOf(-15_00L, USD))
        }

        with(brandCarts.single { it.brandToken == brand2.token.id }.brandPromos.single()) {
            assertThat(minimumAmount).isEqualTo(moneyOf(37_00L, USD))
            assertThat(discountAmount).isEqualTo(moneyOf(5_00L, USD))
            assertThat(promotionValue).isEqualTo(moneyOf(-5_00L, USD))
        }

        assertThat(brandCarts.single { it.brandToken == brand3.token.id }.brandPromos).isEmpty()
    }

    @Test
    fun `cart response contains correct matched promo for Canadian retailer ordering from Canadian brand`() {
        val caPriceProduct = testSetupHelper.publishProduct(brandToken = brand.token)
        val caPriceProductOption = testSetupHelper.createProductOption(
            product.token,
            prices = listOf(
                ProductOption.Price(
                    wholesalePrice = moneyOf(5_00L, CAD),
                    retailPrice = moneyOf(10_00L, CAD),
                    geoConstraint = CAN_GEOCONSTRAINT,
                ),
            ),
        )

        testSetupHelper.updateBrandPromoCollection(brandPromoCollection.token) { event ->
            event.copy(
                brandPromos = listOf(
                    testSetupHelper.createBrandPromo(
                        minimumAmount = moneyOf(100_00L, USD),
                        discountBps = 10_00,
                    ),
                    testSetupHelper.createBrandPromo(
                        minimumAmount = moneyOf(200_00L, USD),
                        discountBps = 20_00,
                    ),
                ),
            )
        }

        val caRetailer = retailerUserTesterFactory.create(currency = USD, country = CAN)

        caRetailer.addToCart(caPriceProduct, caPriceProductOption, quantity = 40L)

        // Ensure that brand total is compared to price tier in the right currency
        // If we assumed cart items were in USD, the retailer would qualify for the higher tier
        with(caRetailer.getCart().brandCarts.single()) {
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isEqualTo("You got 10% off!")
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).endsWith("for 20% off")
            assertThat(promoDescription!!.promoDiscountDescription).isNull()

            val promo = brandPromos.single()
            assertThat(promo.minimumAmount).isEqualTo(moneyOf(100_00L, USD))
            assertThat(promo.discountBps).isEqualTo(10_00L)
        }

        caRetailer.addToCart(caPriceProduct, caPriceProductOption, quantity = 400L)
        with(caRetailer.getCart().brandCarts.single()) {
            assertThat(promoDescription!!.earnedPromoOrMinimumDescription).isEqualTo("You got 20% off!")
            assertThat(promoDescription!!.actionPromoOrMinimumDescription).isNull()
            assertThat(promoDescription!!.promoDiscountDescription).isNull()
        }
    }

    @Test
    fun `calculating promo price for open-sizing cart item`() {
        val (product, productOptions) = prePackTestUtils.makeProductWithVariations(
            brandToken = brand.token,
            variations = listOf(
                ProductVariation("size", "small", type = ProductVariationType.SIZE),
                ProductVariation("size", "large", type = ProductVariationType.SIZE),
            ),
            perStyleMinOrderQuantity = 6L,
        )
        testSetupHelper.createProductBrandPromo(product.token, brand.token, discountBps = 10_00L)

        retailerUser.addToCart(
            product = product,
            productOption = productOptions[0],
            quantity = 8,
        )
        retailerUser.addToCart(
            product = product,
            productOption = productOptions[1],
            quantity = 12,
        )

        with(retailerUser.getCart().getSingleCartItem()) {
            assertThat(price).isEqualTo(moneyOf(20_00L, USD))
            assertThat(totalPrice).isEqualTo(moneyOf(400_00L, USD))
            assertThat(promoPrice!!.discountBps).isEqualTo(10_00L)
            assertThat(promoPrice!!.discountedItemPrice).isEqualTo(moneyOf(18_00L, USD))
            assertThat(totalPriceWithPromos!!.discountBps).isEqualTo(10_00L)
            assertThat(totalPriceWithPromos!!.discountedItemPrice).isEqualTo(moneyOf(360_00L, USD))
        }
    }

    private fun createProductAndOption(
        brandToken: Token<BRAND>,
        wholesalePriceCents: Long,
        preorderable: Boolean = false,
    ): Pair<ProductEvent, ProductOptionEvent> {
        val product = testSetupHelper.publishProduct(brandToken = brandToken, preorderable = preorderable)
        val productOption = testSetupHelper.createProductOption(
            product.token,
            orderabilityType = if (preorderable) PREORDER else IMMEDIATE,
            prices = listOf(
                ProductOption.Price(
                    wholesalePrice = moneyOf(wholesalePriceCents, USD),
                    retailPrice = moneyOf(wholesalePriceCents * 2, USD),
                    geoConstraint = USA_GEOCONSTRAINT,
                ),
            ),
        )
        return Pair(product, productOption)
    }

    @Test
    fun `brand promo tier earned reflects the cart total for a retailer with a First Order Incentive`() {
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(
            productToken = product.token,
            prices = listOf(
                ProductOption.Price(
                    wholesalePrice = moneyOf(5_00L, USD),
                    retailPrice = moneyOf(10_00L, USD),
                    geoConstraint = USA_GEOCONSTRAINT,
                ),
            ),
        )

        testSetupHelper.updateBrandPromoCollection(brandPromoCollection.token) { event ->
            event.copy(
                brandPromos = listOf(
                    testSetupHelper.createBrandPromo(
                        minimumAmount = moneyOf(100_00L, USD),
                        discountBps = 10_00,
                    ),
                    testSetupHelper.createBrandPromo(
                        minimumAmount = moneyOf(500_00L, USD),
                        discountBps = 20_00,
                    ),
                ),
            )
        }

        val usRetailer = retailerUserTesterFactory.create()

        // simplify the test setup by manually creating the first order incentive for retailer
        testSetupHelper.createOffer(
            retailerToken = usRetailer.retailerToken,
            offerName = PERSONALIZED_FIRST_ORDER_INCENTIVE_V1_50_PERCENT,
            discountBps = 50_00L,
            maxOfferAmountMinor = 100_00L,
            retailerCurrency = USD,
            expireAt = clock.currentDateTime().plusDays(7),
            discountLevel = ORDER,
        )

        usRetailer.addToCart(product, productOption, quantity = 4L)
        with(usRetailer.getCart().brandCarts.single()) {
            assertThat(brandPromos).isEmpty()
            assertThat(promoDescription!!.promoDiscountDescription).isNull()
        }

        usRetailer.addToCart(product, productOption, quantity = 40L)
        with(usRetailer.getCart().brandCarts.single()) {
            val promo = brandPromos.single()
            assertThat(promo.minimumAmount).isEqualTo(moneyOf(100_00L, USD))
            assertThat(promo.discountBps).isEqualTo(10_00L)
            assertThat(promoDescription!!.promoDiscountDescription).isNull()
        }

        usRetailer.addToCart(product, productOption, quantity = 400L)
        with(usRetailer.getCart().brandCarts.single()) {
            val promo = brandPromos.single()
            assertThat(promo.minimumAmount).isEqualTo(moneyOf(500_00L, USD))
            assertThat(promo.discountBps).isEqualTo(20_00L)
            assertThat(promoDescription!!.promoDiscountDescription).isNull()
        }
    }

    @Test
    fun `brand promo tier earned reflects the cart total for a Faire Direct retailer with a First Order Incentive`() {
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(
            productToken = product.token,
            prices = listOf(
                ProductOption.Price(
                    wholesalePrice = moneyOf(5_00L, USD),
                    retailPrice = moneyOf(10_00L, USD),
                    geoConstraint = USA_GEOCONSTRAINT,
                ),
            ),
        )

        testSetupHelper.updateBrandPromoCollection(brandPromoCollection.token) { event ->
            event.copy(
                brandPromos = listOf(
                    testSetupHelper.createBrandPromo(
                        minimumAmount = moneyOf(100_00L, USD),
                        discountBps = 10_00,
                    ),
                    testSetupHelper.createBrandPromo(
                        minimumAmount = moneyOf(500_00L, USD),
                        discountBps = 20_00,
                    ),
                ),
            )
        }

        val usRetailer = retailerUserTesterFactory.create()

        createFaireDirectRelationship(brand.token, usRetailer.retailerToken)

        usRetailer.addToCart(product, productOption, quantity = 4L)
        with(usRetailer.getCart().brandCarts.single()) {
            assertThat(brandPromos).isEmpty()
            assertThat(promoDescription!!.promoDiscountDescription).isNull()
        }

        usRetailer.addToCart(product, productOption, quantity = 60L)
        with(usRetailer.getCart().brandCarts.single()) {
            val promo = brandPromos.single()
            assertThat(promo.minimumAmount).isEqualTo(moneyOf(100_00L, USD))
            assertThat(promo.discountBps).isEqualTo(10_00L)
            assertThat(promoDescription!!.promoDiscountDescription).isNull()
        }

        usRetailer.addToCart(product, productOption, quantity = 400L)
        with(usRetailer.getCart().brandCarts.single()) {
            val promo = brandPromos.single()
            assertThat(promo.minimumAmount).isEqualTo(moneyOf(500_00L, USD))
            assertThat(promo.discountBps).isEqualTo(20_00L)
            assertThat(promoDescription!!.promoDiscountDescription).isNull()
        }
    }

    @Test
    fun `a First Order Incentive alone produces no promo description for a brand without brand promos`() {
        brand = testSetupHelper.createBrand()

        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(
            productToken = product.token,
            prices = listOf(
                ProductOption.Price(
                    wholesalePrice = moneyOf(5_00L, USD),
                    retailPrice = moneyOf(10_00L, USD),
                    geoConstraint = USA_GEOCONSTRAINT,
                ),
            ),
        )

        val usRetailer = retailerUserTesterFactory.create()

        // simplify the test setup by manually creating the first order incentive for retailer
        testSetupHelper.createOffer(
            retailerToken = usRetailer.retailerToken,
            offerName = PERSONALIZED_FIRST_ORDER_INCENTIVE_V1_50_PERCENT,
            discountBps = 50_00L,
            maxOfferAmountMinor = 100_00L,
            retailerCurrency = USD,
            expireAt = clock.currentDateTime().plusDays(7),
            discountLevel = ORDER,
        )

        usRetailer.addToCart(product, productOption, quantity = 4L)

        with(usRetailer.getCart().brandCarts.single()) {
            assertThat(brandPromos).isNullOrEmpty()
            val brandPromoDescription = promoDescription!!
            assertThat(brandPromoDescription.actionPromoOrMinimumDescription).isNull()
            assertThat(brandPromoDescription.earnedPromoOrMinimumDescription).isNull()
            assertThat(brandPromoDescription.promoDiscountDescription).isNull()
        }

        usRetailer.addToCart(product, productOption, quantity = 400L)

        with(usRetailer.getCart().brandCarts.single().promoDescription!!) {
            assertThat(actionPromoOrMinimumDescription).isNull()
            assertThat(earnedPromoOrMinimumDescription).isNull()
            assertThat(promoDiscountDescription).isNull()
        }
    }

    private fun createFaireDirectRelationship(
        fdBrandToken: Token<BRAND>,
        retailerToken: Token<RETAILER>,
    ) {
        testSetupHelper.createBrandRelationship(
            brandToken = fdBrandToken,
            retailerToken = retailerToken,
            confirmedAt = clock.currentDateTime(),
        )

        testSetupHelper.createElevateSignupDiscount(
            retailerToken = retailerToken,
            brandToken = fdBrandToken,
            amount = moneyOf(0L, USD),
            amountBps = 50_00L,
            maxAmountCents = 150_00L,
            expiresAt = clock.currentDateTime().plusDays(30),
            freeShippingUntil = clock.currentDateTime().plusYears(1),
        )

        // simplify the test setup by manually creating the first order incentive for retailer
        testSetupHelper.createOffer(
            retailerToken = retailerToken,
            offerName = PERSONALIZED_FIRST_ORDER_INCENTIVE_V1_50_PERCENT,
            discountBps = 50_00L,
            maxOfferAmountMinor = 100_00L,
            retailerCurrency = USD,
            expireAt = clock.currentDateTime().plusDays(7),
            discountLevel = ORDER,
            excludedBrands = listOf(fdBrandToken.id), // Exclude the FD brand
        )
    }
}
