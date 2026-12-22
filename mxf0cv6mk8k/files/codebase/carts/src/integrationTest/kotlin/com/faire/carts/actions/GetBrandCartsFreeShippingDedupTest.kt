package com.faire.carts.actions

import com.faire.address.Country.USA
import com.faire.carts.CartSetting.ENABLE_CART_PROMO_IMPROVEMENTS_260506
import com.faire.carts.MembershipTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingInformation
import com.faire.proto.data.Membership
import com.faire.retailers.insider.MembershipEligibility.NAM_V4_LOW
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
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
internal class GetBrandCartsFreeShippingDedupTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var membershipUtils: MembershipTestUtils

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var retailer: RetailerUserTester

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(ENABLE_CART_PROMO_IMPROVEMENTS_260506, true)

        retailer = retailerUserTesterFactory.create(country = USA, currency = USD)
        membershipUtils.configureAllMembershipBuckets()
    }

    @Test
    @RunJobs
    fun `brand-carts shows promo free shipping and no insider label when retailer is not insider`() {
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 100_00L)
        createFreeShippingPromo(brand.token)
        val product = productBuilderProvider.get()
            .setPricesByWholesale(50_00L)
            .setUnitMultiplier(1L)
            .setMinOrderQuantity(1L)
            .build(brand)
        retailer.addToCart(product, cases = 3)

        val brandCartPreview = retailer.getBrandCarts().brandCarts.single()

        assertThat(brandCartPreview.insiderLabel).isNull()
        assertThat(brandCartPreview.brandPromotionDescription).containsIgnoringCase("free shipping")
    }

    @Test
    @RunJobs
    fun `brand-carts shows insider label when only insider offers free shipping`() {
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 100_00L)
        createDiscountOnlyPromo(brand.token)
        val product = productBuilderProvider.get()
            .setPricesByWholesale(50_00L)
            .setUnitMultiplier(1L)
            .setMinOrderQuantity(1L)
            .build(brand)

        membershipUtils.grantMembershipEligibility(retailer.retailerToken, NAM_V4_LOW)
        membershipUtils.enrollInInsider(
            retailerToken = retailer.retailerToken,
            bucketCode = NAM_V4_LOW,
            state = Membership.State.ACTIVE,
        )
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = retailer.retailerToken,
            brandToken = brand.token,
            freeShippingReason = FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP3_NEW_ARRIVAL_OR_EXCLUSIVE,
            applicableBenefits = ApplicableMembershipBenefits(
                benefits = listOf(INSIDER_FREE_SHIPPING),
            ),
        )

        retailer.addToCart(product, cases = 3)

        val brandCartPreview = retailer.getBrandCarts().brandCarts.single()

        assertThat(brandCartPreview.insiderLabel?.text).isEqualTo("Free shipping unlocked")
        assertThat(brandCartPreview.brandPromotionDescription).contains("12%")
        assertThat(brandCartPreview.brandPromotionDescription).doesNotContainIgnoringCase("free shipping")
    }

    @Test
    @RunJobs
    fun `brand-carts shows brand promo free shipping when brand wins over insider`() {
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 100_00L)
        createFreeShippingPromo(brand.token)
        val product = productBuilderProvider.get()
            .setPricesByWholesale(50_00L)
            .setUnitMultiplier(1L)
            .setMinOrderQuantity(1L)
            .build(brand)

        membershipUtils.grantMembershipEligibility(retailer.retailerToken, NAM_V4_LOW)
        membershipUtils.enrollInInsider(
            retailerToken = retailer.retailerToken,
            bucketCode = NAM_V4_LOW,
            state = Membership.State.ACTIVE,
        )
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = retailer.retailerToken,
            brandToken = brand.token,
            freeShippingReason = FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP3_NEW_ARRIVAL_OR_EXCLUSIVE,
            applicableBenefits = ApplicableMembershipBenefits(
                benefits = listOf(INSIDER_FREE_SHIPPING),
            ),
        )

        retailer.addToCart(product, cases = 3)

        val brandCartPreview = retailer.getBrandCarts().brandCarts.single()

        assertThat(brandCartPreview.insiderLabel).isNull()
        assertThat(brandCartPreview.brandPromotionDescription).containsIgnoringCase("free shipping")
        assertThat(brandCartPreview.brandPromotionDescription).contains("12%")
    }

    @Test
    @RunJobs
    fun `brand-carts shows brand promo free shipping when brand beats a thresholded insider below its minimum`() {
        // Enrolled Insider whose only Insider free shipping is thresholded above the cart total, plus a brand promo that
        // offers free shipping at a lower minimum the cart already meets. Brand promo is the best deal, so Insider must
        // be deduped and the brand promo free shipping must remain visible.
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 100_00L)
        createFreeShippingPromo(brand.token, minimumAmount = moneyOf(100_00L, USD))
        val product = productBuilderProvider.get()
            .setPricesByWholesale(50_00L)
            .setUnitMultiplier(1L)
            .setMinOrderQuantity(1L)
            .build(brand)

        membershipUtils.grantMembershipEligibility(retailer.retailerToken, NAM_V4_LOW)
        membershipUtils.enrollInInsider(
            retailerToken = retailer.retailerToken,
            bucketCode = NAM_V4_LOW,
            state = Membership.State.ACTIVE,
        )
        testSetupHelper.addThresholdedInsiderFreeShippingForRetailer(
            retailerToken = retailer.retailerToken,
            brandToken = brand.token,
            freeShippingReason = FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP_FREE_SHIPPING_WITH_THRESHOLD,
            threshold = moneyOf(300_00L, USD),
        )

        // cart total is $150: below the $300 Insider threshold, above the $100 brand promo minimum.
        retailer.addToCart(product, cases = 3)

        val brandCartPreview = retailer.getBrandCarts().brandCarts.single()

        assertThat(brandCartPreview.brandPromotionDescription).containsIgnoringCase("free shipping")
    }

    @Test
    @RunJobs
    fun `brand-carts shows brand promo free shipping for each brand when brand beats thresholded insider`() {
        membershipUtils.grantMembershipEligibility(retailer.retailerToken, NAM_V4_LOW)
        membershipUtils.enrollInInsider(
            retailerToken = retailer.retailerToken,
            bucketCode = NAM_V4_LOW,
            state = Membership.State.ACTIVE,
        )

        repeat(2) {
            val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 100_00L)
            createFreeShippingPromo(brand.token, minimumAmount = moneyOf(100_00L, USD))
            val product = productBuilderProvider.get()
                .setPricesByWholesale(50_00L)
                .setUnitMultiplier(1L)
                .setMinOrderQuantity(1L)
                .build(brand)
            testSetupHelper.addThresholdedInsiderFreeShippingForRetailer(
                retailerToken = retailer.retailerToken,
                brandToken = brand.token,
                freeShippingReason =
                FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP_FREE_SHIPPING_WITH_THRESHOLD,
                threshold = moneyOf(300_00L, USD),
            )
            // each brand cart total is $150: below the $300 Insider threshold, above the $100 brand promo minimum.
            retailer.addToCart(product, cases = 3)
        }

        val brandCarts = retailer.getBrandCarts().brandCarts
        assertThat(brandCarts).hasSize(2)
        for (brandCartPreview in brandCarts) {
            assertThat(brandCartPreview.brandPromotionDescription).containsIgnoringCase("free shipping")
        }
    }

    private fun createDiscountOnlyPromo(brandToken: Token<BRAND>) {
        testSetupHelper.createBrandPromoCollection(
            brandToken = brandToken,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    discountBps = 12_00L,
                    freeShipping = false,
                ),
            ),
        )
    }

    private fun createFreeShippingPromo(
        brandToken: Token<BRAND>,
        minimumAmount: FaireMoney = moneyOf(200_00L, USD),
    ) {
        testSetupHelper.createBrandPromoCollection(
            brandToken = brandToken,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    discountBps = 12_00L,
                    freeShipping = true,
                    minimumAmount = minimumAmount,
                ),
            ),
        )
    }
}
