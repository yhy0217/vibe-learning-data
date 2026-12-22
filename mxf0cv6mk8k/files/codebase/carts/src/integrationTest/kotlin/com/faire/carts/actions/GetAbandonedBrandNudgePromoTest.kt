package com.faire.carts.actions

import com.faire.brand.promos.BrandPromoDiscountAmountEvent
import com.faire.brand.promos.BrandPromoEvent
import com.faire.carts.retailers.RetailerUserTester
import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.proto.carts.AbandonedBrandCartNudgeResponse.BrandCartPromoState
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.FreeShippingInformation
import com.faire.proto.data.Offer
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.settings.PromotionalDiscountMatchingCap
import com.faire.retailers.insider.MembershipEligibility
import com.faire.test.RunJobs
import misk.testing.MiskTest
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetAbandonedBrandNudgePromoWithProducersTest : GetAbandonedBrandNudgePromoTest(useProducers = true)

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetAbandonedBrandNudgePromoWithoutProducersTest : GetAbandonedBrandNudgePromoTest(useProducers = false)

@TagProductArea(ProductArea.CART)
internal abstract class GetAbandonedBrandNudgePromoTest(
    useProducers: Boolean,
) : GetAbandonedBrandNudgeTestFixture(useProducers) {

    @Test
    fun `test removing of brand free shipping if retailer gets insider free shipping`() {
        val cartToken = retailerUserTester.cartToken

        testSetupHelper.createBrandPromoCollection(
            brand1.token,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    discountBps = 12_00L,
                    freeShipping = true,
                ),
            ),
        )

        retailerUserTester.addToCart(brand1Product1, brand1ProductOption1, 10L)

        // Test with Non Insider
        assertPromotionDescriptionForHidingBrandFreeShipping(cartToken = cartToken, shouldIncludeFreeShipping = false)

        // Setup Insider Membership and Insider benefit
        membershipUtils.configureAllMembershipBuckets()
        val membership = membershipUtils.enrollInInsider(retailerUserTester.retailerToken, MembershipEligibility.NAM_V4_LOW)

        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerUserTester.retailerToken,
            brand1.token,
            freeShippingReason = FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP3_NEW_ARRIVAL_OR_EXCLUSIVE,
        )

        // Test with Insider
        assertPromotionDescriptionForHidingBrandFreeShipping(cartToken = cartToken, shouldIncludeFreeShipping = true)

        membershipUtils.cancelMembership(retailerUserTester.retailerToken, membership.token)

        // Test with Churned Insider
        assertPromotionDescriptionForHidingBrandFreeShipping(cartToken = cartToken, shouldIncludeFreeShipping = false)
    }

    @Test
    fun `fetching abandoned brand cart nudge real-time ordering and response correctness - remove brand free shipping if insider free shipping applied`() {
        val cartToken = retailerUserTester.cartToken

        // the response should be empty since there is not abandoned cart for a new retailer
        assertThat(retailerUserTester.getAbandonedBrandCartNudge(cartToken).brandToken).isNull()

        retailerUserTester.addToCart(brand1Product1, brand1ProductOption1, 10L)
        retailerUserTester.addToCart(brand1Product1, brand1ProductOption2, 5L)

        clock.advance(5, TimeUnit.SECONDS)
        retailerUserTester.addToCart(brand2Product, brand2ProductOption, 5L)

        // We should get brand2 because brand2 was updated later
        with(retailerUserTester.getAbandonedBrandCartNudge(retailerUserTester.cartToken)) {
            assertThat(brandToken).isEqualTo(brand2.token.id)
            assertThat(brandName).isEqualTo(brand2.name)
            // 5 * 50_00L
            assertThat(brandCartTotal).isEqualToUSD(250_00L)
            assertThat(brandMinimum).isEqualToUSD(44_00L)
            // 44_00L - 5 * 50_00L
            assertThat(amountBelowMinimum).isEqualToUSD(-206_00L)
            assertThat(brandCartSize).isEqualTo(1)
            assertThat(promotionDescription).isNull()
            assertThat(brandAvatarImage?.url).isEqualTo("https://brand2.jpg")
            assertThat(brandCartItemImages.single().url).isEqualTo(brand2Product.bestImage!!.url)
            assertThat(showInsiderLabel).isFalse()
            assertThat(showTopShopBadge).isFalse()
        }

        clock.advance(5, TimeUnit.SECONDS)
        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 15L,
                ),
            ),
        )

        // We should get brand1 because brand1 was updated later now
        with(retailerUserTester.getAbandonedBrandCartNudge(cartToken)) {
            assertThat(brandToken).isEqualTo(brand1.token.id)
            assertThat(brandName).isEqualTo(brand1.name)
            // 15 * 50_00L + 5 * 20_00L
            assertThat(brandCartTotal).isEqualToUSD(850_00L)
            assertThat(brandMinimum).isEqualToUSD(99_00L)
            // 99_00L - (15 * 50_00L + 5 * 20_00L)
            assertThat(amountBelowMinimum).isEqualToUSD(-751_00L)
            assertThat(brandCartSize).isEqualTo(2)
            assertThat(promotionDescription).isNull()
            assertThat(brandAvatarImage?.url).isEqualTo("https://brand1.jpg")
            assertThat(brandCartItemImages.map { it.url }).containsExactlyInAnyOrder(
                brand1Product1.bestImage!!.url,
                brand1Product2.bestImage!!.url,
            )
            assertThat(showInsiderLabel).isFalse()
            assertThat(showTopShopBadge).isFalse()
        }

        testSetupHelper.createBrandPromoCollection(
            brand2.token,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(10_00L, CurrencyUnit.USD),
                    discountBps = 10_00L,
                    freeShipping = true,
                ),
            ),
        )

        // We should get brand2 because brand2 has a promotion now
        // product requirement:
        // A = time since latest non-promo brand cart was abandoned
        // B = time since latest promo brand cart was abandoned
        // If A < B + 24 hours, show nudge for promo brand cart. Else, show nudge for non-promo brand cart
        with(retailerUserTester.getAbandonedBrandCartNudge(cartToken)) {
            assertThat(brandToken).isEqualTo(brand2.token.id)
            assertThat(brandName).isEqualTo(brand2.name)
            // 5 * 50_00L
            assertThat(brandCartTotal).isEqualToUSD(250_00L)
            assertThat(brandMinimum).isEqualToUSD(44_00L)
            // 44_00L - 5 * 50_00L
            assertThat(amountBelowMinimum).isEqualToUSD(-206_00L)
            assertThat(brandCartSize).isEqualTo(1)
            assertThat(promotionDescription).isEqualTo("10% off + free shipping")
            assertThat(brandAvatarImage?.url).isEqualTo("https://brand2.jpg")
            assertThat(brandCartItemImages.single().url).isEqualTo(brand2Product.bestImage!!.url)
            assertThat(showInsiderLabel).isFalse()
            assertThat(showTopShopBadge).isFalse()
        }

        clock.advance(12, TimeUnit.HOURS)
        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 10L,
                ),
            ),
        )

        // setup insider benefit
        membershipUtils.configureAllMembershipBuckets()
        membershipUtils.enrollInInsider(retailerUserTester.retailerToken, MembershipEligibility.NAM_V4_LOW)
        setupInsiderMembership(retailerUserTester.retailerToken, brand2.token)

        // We should still get brand2 because brand2 has a promotion now
        // brand1 is only update 12 hour + 5 seconds after brand2
        with(retailerUserTester.getAbandonedBrandCartNudge(cartToken)) {
            assertThat(brandToken).isEqualTo(brand2.token.id)
            assertThat(brandName).isEqualTo(brand2.name)
            // 5 * 50_00L
            assertThat(brandCartTotal).isEqualToUSD(250_00L)
            assertThat(brandMinimum).isEqualToUSD(44_00L)
            // 44_00L - 5 * 50_00L
            assertThat(amountBelowMinimum).isEqualToUSD(-206_00L)
            assertThat(brandCartSize).isEqualTo(1)
            assertThat(promotionDescription).isEqualTo("10% off")
            assertThat(brandAvatarImage?.url).isEqualTo("https://brand2.jpg")
            assertThat(brandCartItemImages.single().url).isEqualTo(brand2Product.bestImage!!.url)
            assertThat(showInsiderLabel).isTrue()
            assertThat(showTopShopBadge).isFalse()
        }

        clock.advance(12, TimeUnit.HOURS)
        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 10L,
                ),
            ),
        )

        // We should get brand1 because brand1 is updated 24 hour + 5 seconds after the promotion brand
        with(retailerUserTester.getAbandonedBrandCartNudge(cartToken)) {
            assertThat(brandToken).isEqualTo(brand1.token.id)
            assertThat(brandName).isEqualTo(brand1.name)
            // 10 * 50_00L + 5 * 20_00L
            assertThat(brandCartTotal).isEqualToUSD(600_00L)
            assertThat(brandMinimum).isEqualToUSD(99_00L)
            // 99_00L - (15 * 50_00L + 5 * 20_00L)
            assertThat(amountBelowMinimum).isEqualToUSD(-501_00L)
            assertThat(brandCartSize).isEqualTo(2)
            assertThat(promotionDescription).isNull()
            assertThat(brandAvatarImage?.url).isEqualTo("https://brand1.jpg")
            assertThat(brandCartItemImages.map { it.url }).containsExactlyInAnyOrder(
                brand1Product1.bestImage!!.url,
                brand1Product2.bestImage!!.url,
            )
            assertThat(showInsiderLabel).isFalse()
            assertThat(showTopShopBadge).isFalse()
        }

        testSetupHelper.createBrandPromoCollection(
            brand1.token,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(10_00L, CurrencyUnit.USD),
                    discountBps = 10_00L,
                    freeShipping = false,
                ),
            ),
        )

        with(retailerUserTester.getAbandonedBrandCartNudge(cartToken)) {
            assertThat(brandToken).isEqualTo(brand1.token.id)
            assertThat(brandName).isEqualTo(brand1.name)
            // 10 * 50_00L + 5 * 20_00L
            assertThat(brandCartTotal).isEqualToUSD(600_00L)
            assertThat(brandMinimum).isEqualToUSD(99_00L)
            // 99_00L - (15 * 50_00L + 5 * 20_00L)
            assertThat(amountBelowMinimum).isEqualToUSD(-501_00L)
            assertThat(brandCartSize).isEqualTo(2)
            assertThat(promotionDescription).isEqualTo("10% off")
            assertThat(brandAvatarImage?.url).isEqualTo("https://brand1.jpg")
            assertThat(brandCartItemImages.map { it.url }).containsExactlyInAnyOrder(
                brand1Product1.bestImage!!.url,
                brand1Product2.bestImage!!.url,
            )
            assertThat(showInsiderLabel).isFalse()
            assertThat(showTopShopBadge).isFalse()
        }
    }

    @Test
    fun `fetching abandoned top shop brand cart nudge should have showTopShopBadge as true`() {
        val cartToken = retailerUserTester.cartToken
        testSetupHelper.updateBrand(brand1.token) { event -> event.copy(isCurrentlyTopShop = true) }
        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 10L,
                ),
            ),
        )

        with(retailerUserTester.getAbandonedBrandCartNudge(cartToken)) {
            assertThat(brandToken).isEqualTo(brand1.token.id)
            assertThat(brandName).isEqualTo(brand1.name)
            // 10 * 50_00L
            assertThat(brandCartTotal).isEqualToUSD(500_00L)
            assertThat(brandMinimum).isEqualToUSD(99_00L)
            // 99_00L - (10 * 50_00L)
            assertThat(amountBelowMinimum).isEqualToUSD(-401_00L)
            assertThat(brandCartSize).isEqualTo(1)
            assertThat(promotionDescription).isNull()
            assertThat(brandAvatarImage?.url).isEqualTo("https://brand1.jpg")
            assertThat(brandCartItemImages.single().url).isEqualTo(brand1Product1.bestImage!!.url)
            assertThat(showInsiderLabel).isFalse()
            assertThat(showTopShopBadge).isTrue()
        }
    }

    @Test
    fun `showTopShopBadge should be false if the retailer is not enrolled as an insider`() {
        val cartToken = retailerUserTester.cartToken
        setupInsiderMembership(retailerUserTester.retailerToken, brand1.token)
        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 10L,
                ),
            ),
        )

        with(retailerUserTester.getAbandonedBrandCartNudge(cartToken)) {
            assertThat(brandToken).isEqualTo(brand1.token.id)
            assertThat(showInsiderLabel).isFalse()
        }
    }

    @Test
    fun `get nudge with faire direct fixed amount discount`() {
        testSetupHelper.createElevateSignupDiscount(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand1.token,
            amount = moneyOf(100_00L, CurrencyUnit.USD),
            expiresAt = clock.currentDateTime().plusDays(30),
            freeShippingUntil = clock.currentDateTime().plusYears(1),
        )
        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 2L,
                ),
            ),
        )

        with(retailerUserTester.getAbandonedBrandCartNudge(retailerUserTester.cartToken)) {
            assertThat(brandToken).isEqualTo(brand1.token.id)
            assertThat(promotionDescription).isEqualTo("$100 off & free shipping")
            assertThat(promoState).isEqualTo(BrandCartPromoState.SINGLE_PROMO)
        }
    }

    @Test
    fun `get nudge with faire direct percentage discount`() {
        testSetupHelper.createElevateSignupDiscount(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand1.token,
            amount = moneyOf(0, CurrencyUnit.USD),
            amountBps = 50_00L,
            maxAmountCents = 100_00L,
            expiresAt = clock.currentDateTime().plusDays(30),
            freeShippingUntil = clock.currentDateTime().plusYears(1),
        )
        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 2L,
                ),
            ),
        )

        val expectedPromoDescription = stringTranslator.get(
            "faire_direct.percentage_discount_banner.title.brand_page",
            "50",
        )
        with(retailerUserTester.getAbandonedBrandCartNudge(retailerUserTester.cartToken)) {
            assertThat(brandToken).isEqualTo(brand1.token.id)
            assertThat(promotionDescription).isEqualTo(expectedPromoDescription)
            assertThat(promoState).isEqualTo(BrandCartPromoState.SINGLE_PROMO)
        }
    }

    @Test
    fun `should get MULTIPLE_PROMOS when brand promotion and faire funded promotion available at the same time`() {
        testSetupHelper.createOffer(
            retailerToken = retailerUserTester.retailerToken,
            offerName = Offer.RetailerOfferName.OPENING_ORDER_DISCOUNT,
            discountBps = 20_00L,
            expireAt = clock.currentDateTime().plusDays(100),
        )
        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 10L,
                ),
            ),
        )

        // We should get SINGLE_PROMO because we only have faire funded promotion
        with(retailerUserTester.getAbandonedBrandCartNudge(retailerUserTester.cartToken)) {
            assertThat(brandToken).isEqualTo(brand1.token.id)
            assertThat(promotionDescription).isEqualTo("20% off")
            assertThat(promoState).isEqualTo(BrandCartPromoState.SINGLE_PROMO)
        }

        testSetupHelper.createBrandPromoCollection(
            brand1.token,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(10_00L, CurrencyUnit.USD),
                    discountBps = 10_00L,
                    freeShipping = true,
                ),
            ),
        )

        // We should get MULTIPLE_PROMOS because we have faire funded promo and brand promo at the same time
        with(retailerUserTester.getAbandonedBrandCartNudge(retailerUserTester.cartToken)) {
            assertThat(brandToken).isEqualTo(brand1.token.id)
            assertThat(promotionDescription).isEqualTo("10% off + free shipping")
            assertThat(promoState).isEqualTo(BrandCartPromoState.MULTIPLE_PROMOS)
        }
    }

    @Test
    @RunJobs
    fun `promoDisplayTexts test free shipping only promo when insider is applicable - brand free shipping should not show`() {
        val cartToken = retailerUserTester.cartToken

        membershipUtils.configureAllMembershipBuckets()
        membershipUtils.enrollInInsider(retailerUserTester.retailerToken, MembershipEligibility.NAM_V4_LOW)
        setupInsiderMembership(retailerUserTester.retailerToken, brand1.token)

        setupPromoCollectionAndUpdateCart(
            retailerUser = retailerUserTester,
            brandPromos = listOf(
                BrandPromoEvent(
                    token = Token.generate(),
                    minimumCents = 150_00L,
                    freeShipping = true,
                    productToken = null,
                    discountCents = null,
                    discountBps = null,
                    countries = setOf(),
                    countryGroups = setOf(),
                    currency = CurrencyUnit.USD,
                    discountAmounts = listOf(),
                    orderIndex = null,
                ),
            ),
        )

        with(retailerUserTester.getAbandonedBrandCartNudge(cartToken)) {
            assertThat(brandToken).isEqualTo(brand1.token.id)
            assertThat(brandName).isEqualTo(brand1.name)
            assertThat(promotionDescription).isNull()
        }

        clock.advance(5, TimeUnit.DAYS)

        setupPromoCollectionAndUpdateCart(
            retailerUser = retailerUserTester,
            code = "10OFF",
            brandPromos = listOf(
                BrandPromoEvent(
                    token = Token.generate(),
                    minimumCents = 100_00L,
                    freeShipping = true,
                    productToken = null,
                    discountCents = null,
                    discountBps = null,
                    countries = setOf(),
                    countryGroups = setOf(),
                    currency = CurrencyUnit.USD,
                    discountAmounts = listOf(),
                    orderIndex = null,
                ),
                BrandPromoEvent(
                    token = Token.generate(),
                    discountCents = 10_00L,
                    minimumCents = 150_00L,
                    freeShipping = true,
                    discountAmounts = listOf(BrandPromoDiscountAmountEvent(moneyOf(10_00L, USD))),
                    productToken = null,
                    discountBps = null,
                    countries = setOf(),
                    countryGroups = setOf(),
                    currency = CurrencyUnit.USD,
                    orderIndex = null,
                ),
            ),
        )

        with(retailerUserTester.getAbandonedBrandCartNudge(cartToken)) {
            assertThat(brandToken).isEqualTo(brand1.token.id)
            assertThat(brandName).isEqualTo(brand1.name)
            assertThat(promotionDescription).isEqualTo("$10 off")
        }
    }

    @Test
    @RunJobs
    fun `AbandonedBrandCartNudge - brand two tier free shipping only promos should not show when insider free shipping applied`() {
        val cartToken = retailerUserTester.cartToken

        membershipUtils.configureAllMembershipBuckets()
        membershipUtils.enrollInInsider(retailerUserTester.retailerToken, MembershipEligibility.NAM_V4_LOW)
        setupInsiderMembership(retailerUserTester.retailerToken, brand1.token)

        setupPromoCollectionAndUpdateCart(
            retailerUser = retailerUserTester,
            brandPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(150_00L, USD),
                    freeShipping = true,
                ),
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(250_00L, USD),
                    freeShipping = true,
                ),
            ),
        )

        with(retailerUserTester.getAbandonedBrandCartNudge(cartToken)) {
            assertThat(brandToken).isEqualTo(brand1.token.id)
            assertThat(brandName).isEqualTo(brand1.name)
            assertThat(promotionDescription).isNull()
        }
    }

    @Test
    @RunJobs
    fun `preorder exclusion market promo is displayed correctly when cart has no preorders`() {
        val promotionalEvent = testSetupHelper.createPromotionalEvent()
        testSetupHelper.createPromotionalDiscountMatchingCap(
            promotionalEventType = promotionalEvent.event!!.eventType!!,
            configurationType = PromotionalDiscountMatchingCap.ConfigurationType.PERCENTAGE_MATCH,
            discountMatchCapBps = 10_00L,
        )
        val brandPromoCollection = testSetupHelper.createMarketPromoCollection(
            brandToken = brand1.token,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(100_00L, CurrencyUnit.USD),
                    discountBps = 10_00L,
                    freeShipping = true,
                ),
            ),
        )
        testSetupHelper.activateMarketPromoCollection(promotionalEvent, brandPromoCollection)
        retailerUserTester.addToCart(brand1Product1, brand1ProductOption1)
        val cartToken = retailerUserTester.cartToken

        assertThat(retailerUserTester.getAbandonedBrandCartNudge(cartToken).promotionDescription)
            .isEqualTo("20% off + free shipping")
    }

    @Test
    @RunJobs
    fun `preorder exclusion market promo is displayed correctly when cart has preorders`() {
        val promotionalEvent = testSetupHelper.createPromotionalEvent()
        testSetupHelper.createPromotionalDiscountMatchingCap(
            promotionalEventType = promotionalEvent.event!!.eventType!!,
            configurationType = PromotionalDiscountMatchingCap.ConfigurationType.PERCENTAGE_MATCH,
            discountMatchCapBps = 10_00L,
        )
        val brandPromoCollection = testSetupHelper.createMarketPromoCollection(
            brandToken = brand1.token,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(100_00L, CurrencyUnit.USD),
                    discountBps = 10_00L,
                    freeShipping = true,
                ),
            ),
        )
        testSetupHelper.activateMarketPromoCollection(promotionalEvent, brandPromoCollection)

        val brand1PreorderOption = testSetupHelper.createProductOption(
            brand1Product1.token,
            orderabilityType = PREORDER,
            expectedShipDate = clock.currentDateTime().plusDays(10),
        )
        retailerUserTester.addToCart(brand1Product1, brand1ProductOption1)
        retailerUserTester.addToCart(brand1Product1, brand1PreorderOption)
        val cartToken = retailerUserTester.cartToken

        assertThat(retailerUserTester.getAbandonedBrandCartNudge(cartToken).promotionDescription)
            .isEqualTo("20% off + free shipping")
    }

    private fun setupPromoCollectionAndUpdateCart(
        retailerUser: RetailerUserTester,
        brandPromos: List<BrandPromoEvent>,
        code: String = "PromoCode",
    ) {
        testSetupHelper.createBrandPromoCollection(
            brandToken = brand1.token,
            code = code,
            endAt = clock.currentDateTime().plusDays(2),
            childPromos = brandPromos,
        )

        retailerUser.addToCart(brand1Product1, brand1ProductOption1, 15)
    }
}
