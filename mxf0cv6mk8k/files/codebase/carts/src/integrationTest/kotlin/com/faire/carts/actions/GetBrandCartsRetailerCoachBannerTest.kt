package com.faire.carts.actions

import com.faire.carts.BrandCartDetailsComputer
import com.faire.carts.CartSetting
import com.faire.carts.CoreCartSetting
import com.faire.carts.MembershipTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.proto.carts.CartRetailerCoachBanner
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING
import com.faire.proto.data.Membership
import com.faire.retailers.client.FakeRetailersServiceClient
import com.faire.retailers.insider.InsiderCoreSetting
import com.faire.retailers.insider.MembershipEligibility
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.OPENING_SOON)
internal class GetBrandCartsRetailerCoachBannerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var membershipTestUtils: MembershipTestUtils

    @Inject
    private lateinit var brandCartDetailsComputer: BrandCartDetailsComputer

    @Inject
    private lateinit var retailersServiceClient: FakeRetailersServiceClient

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var clock: TestClock

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        membershipTestUtils.configureAllMembershipBuckets()
    }

    @Test
    fun `populates retailerCoachBanner on first page when retailer is eligible`() {
        retailersServiceClient.setExpectedRetailerCoachEligibility(retailerUser.retailerToken, true)
        addBrandWithItemInCart()

        val response = retailerUser.getBrandCarts()

        assertThat(response.retailerCoachBanner).isEqualTo(
            CartRetailerCoachBanner(
                title = "Talk to a retail expert about what to stock for opening day",
                subtitle = "They’ll review your cart and recommend products that fit your store.",
                ctaText = "Book a call",
                modalParam = "retailer_coach_booking_modal",
            ),
        )
    }

    @Test
    fun `does not populate retailerCoachBanner when carts kill switch is disabled`() {
        settingsMutator.writeSingleValue(CartSetting.ENABLE_RETAILER_COACH_CART_BANNER_261211, false)
        retailersServiceClient.setExpectedRetailerCoachEligibility(retailerUser.retailerToken, true)
        addBrandWithItemInCart()

        assertThat(retailerUser.getBrandCarts().retailerCoachBanner).isNull()
    }

    @Test
    fun `does not populate retailerCoachBanner when retailer is not eligible`() {
        retailersServiceClient.setExpectedRetailerCoachEligibility(retailerUser.retailerToken, false)
        addBrandWithItemInCart()

        assertThat(retailerUser.getBrandCarts().retailerCoachBanner).isNull()
    }

    @Test
    fun `does not populate retailerCoachBanner on mobile app`() {
        retailersServiceClient.setExpectedRetailerCoachEligibility(retailerUser.retailerToken, true)
        addBrandWithItemInCart()

        val response = actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getBrandCarts()
        }

        assertThat(response.retailerCoachBanner).isNull()
    }

    @Test
    fun `does not populate retailerCoachBanner on paginated follow-up page`() {
        retailersServiceClient.setExpectedRetailerCoachEligibility(retailerUser.retailerToken, true)
        addBrandWithItemInCart()
        addBrandWithItemInCart()

        val firstPage = retailerUser.getBrandCarts(maxResults = 1)
        assertThat(firstPage.retailerCoachBanner).isNotNull()
        assertThat(firstPage.cursor).isNotNull()

        val secondPage = retailerUser.getBrandCarts(maxResults = 1, cursor = firstPage.cursor)
        assertThat(secondPage.retailerCoachBanner).isNull()
    }

    @Test
    fun `prioritizes retailerCoachBanner over insiderBanner when both are eligible`() {
        retailersServiceClient.setExpectedRetailerCoachEligibility(retailerUser.retailerToken, true)
        membershipTestUtils.enrollInInsider(
            retailerUser.retailerToken,
            MembershipEligibility.NAM_V4_LOW,
            state = Membership.State.TRIALING,
        )
        settingsMutator.writeSingleValue(InsiderCoreSetting.INSIDER_NUX_XP_260508, true)
        addBrandWithItemInCart(addIfsBenefits = true)

        val response = retailerUser.getBrandCarts()

        assertThat(response.retailerCoachBanner).isNotNull()
        assertThat(response.insiderBanner).isNull()
    }

    @Test
    fun `prioritizes retailerCoachBanner over promoAlertBanner when both are eligible`() {
        settingsMutator.writeSingleValue(CoreCartSetting.ENABLE_ON_SALE_CART_PRIORITIZATION_261202, true)
        addBrandWithItemInCart(addEndingSoonPromo = true)

        retailersServiceClient.setExpectedRetailerCoachEligibility(retailerUser.retailerToken, true)
        val prioritizedResponse = retailerUser.getBrandCarts()
        assertThat(prioritizedResponse.retailerCoachBanner).isNotNull()
        assertThat(prioritizedResponse.promoAlertBanner).isNull()

        retailersServiceClient.setExpectedRetailerCoachEligibility(retailerUser.retailerToken, false)
        val fallbackResponse = retailerUser.getBrandCarts()
        assertThat(fallbackResponse.retailerCoachBanner).isNull()
        assertThat(fallbackResponse.promoAlertBanner).isNotNull()
    }

    @Test
    fun `fails closed and returns carts when eligibility rpc fails`() {
        retailersServiceClient.failRetailerCoachEligibilityLookups(RuntimeException("retailers unavailable"))
        addBrandWithItemInCart()

        val response = retailerUser.getBrandCarts()

        assertThat(response.brandCarts).hasSize(1)
        assertThat(response.retailerCoachBanner).isNull()
    }

    private fun addBrandWithItemInCart(
        addIfsBenefits: Boolean = false,
        addEndingSoonPromo: Boolean = false,
    ) {
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        if (addEndingSoonPromo) {
            testSetupHelper.createBrandPromoCollection(
                brandToken = brand.token,
                code = "ENDING_SOON",
                endAt = clock.currentDateTime().plusDays(2),
                childPromos = listOf(
                    testSetupHelper.createBrandPromo(discountCents = 10_00L),
                ),
            )
        }
        val product = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        if (addIfsBenefits) {
            testSetupHelper.addInsiderBenefitsForRetailer(
                retailerToken = retailerUser.retailerToken,
                brandToken = brand.token,
                applicableBenefits = ApplicableMembershipBenefits(benefits = listOf(INSIDER_FREE_SHIPPING)),
            )
        }
        retailerUser.addToCart(product, productOption, 30L)
        brandCartDetailsComputer.updateBrandCartDetails(
            retailerToken = retailerUser.retailerToken,
            brandTokens = setOf(brand.token),
        )
    }
}
