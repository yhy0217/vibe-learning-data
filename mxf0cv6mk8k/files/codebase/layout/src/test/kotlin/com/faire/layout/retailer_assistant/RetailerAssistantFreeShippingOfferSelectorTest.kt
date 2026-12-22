package com.faire.layout.retailer_assistant

import com.faire.brand.promos.FaireFundedPromo
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.retailer_assistant.RetailerAssistantFreeShippingOfferSelector.BrandPromoBannerTier
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType
import com.faire.proto.data.FaireFundedPromo.PromoType
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.InformationMessage.Style
import com.faire.proto.data.Membership
import com.faire.proto.data.Retailer
import com.faire.proto.data.Retailer.InsiderMembershipState
import com.faire.proto.data.RetailerAssistantBrand.ShippingAndBenefits.FreeShippingOffer
import com.faire.proto.retailers.free_shipping.DetailedFreeShippingReason
import com.faire.proto.retailers.free_shipping.InsiderBrandBenefits
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.MethodSource

@TagProductArea(ProductArea.BRAND_PROMOS)
internal class RetailerAssistantFreeShippingOfferSelectorTest {
    private val retailer = Retailer(token = "r_retailer")
    private val freeShippingBenefits =
        ApplicableMembershipBenefits(benefits = listOf(ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING))

    @Test
    fun `returns no brand promo offer when no highest tier gives free shipping`() {
        val tiers = listOf(tier(freeShipping = false, freeShippingMinimum = null))

        assertThat(RetailerAssistantFreeShippingOfferSelector.brandPromoOffer(tiers)).isNull()
    }

    @Test
    fun `states the free-shipping minimum`() {
        val tiers = listOf(tier(freeShipping = true, freeShippingMinimum = usd(200_00)))

        assertThat(RetailerAssistantFreeShippingOfferSelector.brandPromoOffer(tiers)).isEqualTo(
            FreeShippingOffer(reason = FreeShippingReason.BRAND_DISCOUNT, threshold = usd(200_00)),
        )
    }

    @Test
    fun `states the lowest free-shipping minimum across promos`() {
        val tiers = listOf(
            tier(freeShipping = true, freeShippingMinimum = usd(300_00)),
            tier(freeShipping = true, freeShippingMinimum = usd(250_00)),
            tier(freeShipping = false, freeShippingMinimum = null),
        )

        assertThat(RetailerAssistantFreeShippingOfferSelector.brandPromoOffer(tiers)).isEqualTo(
            FreeShippingOffer(reason = FreeShippingReason.BRAND_DISCOUNT, threshold = usd(250_00)),
        )
    }

    @Test
    fun `offers free shipping on any order when the free-shipping minimum is zero`() {
        val tiers = listOf(tier(freeShipping = true, freeShippingMinimum = usd(0)))

        assertThat(RetailerAssistantFreeShippingOfferSelector.brandPromoOffer(tiers)).isEqualTo(
            FreeShippingOffer(reason = FreeShippingReason.BRAND_DISCOUNT, threshold = null),
        )
    }

    @Test
    fun `offers free shipping on any order when no free-shipping minimum is known`() {
        val tiers = listOf(tier(freeShipping = true, freeShippingMinimum = null))

        assertThat(RetailerAssistantFreeShippingOfferSelector.brandPromoOffer(tiers)).isEqualTo(
            FreeShippingOffer(reason = FreeShippingReason.BRAND_DISCOUNT, threshold = null),
        )
    }

    @Test
    fun `offers free shipping on any order when one free-shipping promo has no known minimum`() {
        val tiers = listOf(
            tier(freeShipping = true, freeShippingMinimum = usd(250_00)),
            tier(freeShipping = true, freeShippingMinimum = null),
        )

        assertThat(RetailerAssistantFreeShippingOfferSelector.brandPromoOffer(tiers)).isEqualTo(
            FreeShippingOffer(reason = FreeShippingReason.BRAND_DISCOUNT, threshold = null),
        )
    }

    @Test
    fun `offers free shipping on any order when a free-shipping minimum has no cents`() {
        val tiers = listOf(
            tier(freeShipping = true, freeShippingMinimum = usd(250_00)),
            tier(freeShipping = true, freeShippingMinimum = FaireMoney(currency = "USD")),
        )

        assertThat(RetailerAssistantFreeShippingOfferSelector.brandPromoOffer(tiers)).isEqualTo(
            FreeShippingOffer(reason = FreeShippingReason.BRAND_DISCOUNT, threshold = null),
        )
    }

    @Test
    fun `maps the Faire Direct sign-up incentive to a Faire Direct free-shipping offer`() {
        assertThat(RetailerAssistantFreeShippingOfferSelector.faireFundedOffer(faireFundedPromo(PromoType.FAIRE_DIRECT_SIGN_UP_INCENTIVE)))
            .isEqualTo(FreeShippingOffer(reason = FreeShippingReason.FAIRE_DIRECT_FREE_SHIPPING))
    }

    @ParameterizedTest
    @EnumSource(
        value = PromoType::class,
        names = ["FAIRE_DIRECT_SIGN_UP_INCENTIVE", "NEW_ARRIVALS_FREE_SHIPPING"],
        mode = EnumSource.Mode.EXCLUDE,
    )
    fun `states a free-shipping Faire-funded promo type without a checkout reason as UNKNOWN`(promoType: PromoType) {
        assertThat(RetailerAssistantFreeShippingOfferSelector.faireFundedOffer(faireFundedPromo(promoType)))
            .isEqualTo(FreeShippingOffer(reason = FreeShippingReason.UNKNOWN))
    }

    @Test
    fun `returns no Faire-funded offer for a promo without free shipping or no promo`() {
        val noFreeShipping = faireFundedPromo(PromoType.NEW_ARRIVALS_FREE_SHIPPING, freeShipping = false)

        assertThat(RetailerAssistantFreeShippingOfferSelector.faireFundedOffer(noFreeShipping)).isNull()
        assertThat(RetailerAssistantFreeShippingOfferSelector.faireFundedOffer(null)).isNull()
    }

    @Test
    fun `recognizes only Insider free-shipping reasons`() {
        with(RetailerAssistantFreeShippingOfferSelector) {
            assertThat(isInsiderFreeShippingReason(FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING)).isTrue()
            assertThat(isInsiderFreeShippingReason(FreeShippingReason.BRAND_DISCOUNT)).isFalse()
            assertThat(isInsiderFreeShippingReason(null)).isFalse()
        }
    }

    @Test
    fun `drops a zero threshold`() {
        assertThat(RetailerAssistantFreeShippingOfferSelector.thresholdOffer(FreeShippingReason.UNKNOWN, usd(0)))
            .isEqualTo(FreeShippingOffer(reason = FreeShippingReason.UNKNOWN))
    }

    @Test
    fun `keeps a non-zero threshold`() {
        assertThat(RetailerAssistantFreeShippingOfferSelector.thresholdOffer(FreeShippingReason.UNKNOWN, usd(150_00)))
            .isEqualTo(FreeShippingOffer(reason = FreeShippingReason.UNKNOWN, threshold = usd(150_00)))
    }

    @Test
    fun `states no threshold when none is known`() {
        assertThat(RetailerAssistantFreeShippingOfferSelector.thresholdOffer(FreeShippingReason.UNKNOWN, null))
            .isEqualTo(FreeShippingOffer(reason = FreeShippingReason.UNKNOWN))
    }

    @ParameterizedTest
    @MethodSource("insiderPdpBannerStyleCases")
    fun `predicts the style of the Insider PDP banner`(
        state: InsiderMembershipState,
        platform: Platform,
        openingOrderDiscountBps: Int?,
        expectedStyle: Style?,
    ) {
        assertThat(
            RetailerAssistantFreeShippingOfferSelector.insiderPdpBannerStyle(
                retailer = retailer,
                insiderMembershipState = state,
                insiderBenefits = freeShippingBenefits.copy(openingOrderDiscountBps = openingOrderDiscountBps),
                isMobileApp = platform == Platform.MOBILE_APP,
                isMobileWeb = platform == Platform.MOBILE_WEB,
            ),
        ).isEqualTo(expectedStyle)
    }

    @Test
    fun `predicts no Insider PDP banner for an active member`() {
        val activeMember = retailer.copy(memberships = listOf(Membership(type = Membership.Type.SELECT, active = true)))

        assertThat(
            RetailerAssistantFreeShippingOfferSelector.insiderPdpBannerStyle(
                retailer = activeMember,
                insiderMembershipState = InsiderMembershipState.ACTIVE,
                insiderBenefits = freeShippingBenefits,
                isMobileApp = true,
                isMobileWeb = false,
            ),
        ).isNull()
    }

    @Test
    fun `predicts no Insider PDP banner when the brand has only an Insider discount`() {
        val discountOnlyBenefits =
            ApplicableMembershipBenefits(benefits = listOf(ApplicableMembershipBenefitType.INSIDER_DISCOUNT_BPS))

        assertThat(eligibleWebInsiderPdpBannerStyle(discountOnlyBenefits)).isNull()
    }

    @Test
    fun `predicts no Insider PDP banner when Insider benefits are unknown`() {
        assertThat(eligibleWebInsiderPdpBannerStyle(insiderBenefits = null)).isNull()
    }

    @Test
    fun `finds an Insider free-shipping offer from applicable benefits or an Insider free-shipping reason`() {
        with(RetailerAssistantFreeShippingOfferSelector) {
            assertThat(hasInsiderFreeShippingOffer(InsiderBrandBenefits(applicableMembershipBenefits = freeShippingBenefits)))
                .isTrue()
            assertThat(
                hasInsiderFreeShippingOffer(
                    InsiderBrandBenefits(
                        detailedFreeShippingReason = DetailedFreeShippingReason(
                            reason = FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING,
                        ),
                    ),
                ),
            ).isTrue()
            assertThat(
                hasInsiderFreeShippingOffer(
                    InsiderBrandBenefits(
                        applicableMembershipBenefits = ApplicableMembershipBenefits(
                            benefits = listOf(ApplicableMembershipBenefitType.INSIDER_DISCOUNT_BPS),
                        ),
                    ),
                ),
            ).isFalse()
            assertThat(hasInsiderFreeShippingOffer(null)).isFalse()
        }
    }

    private fun eligibleWebInsiderPdpBannerStyle(insiderBenefits: ApplicableMembershipBenefits?): Style? {
        return RetailerAssistantFreeShippingOfferSelector.insiderPdpBannerStyle(
            retailer = retailer,
            insiderMembershipState = InsiderMembershipState.ELIGIBLE,
            insiderBenefits = insiderBenefits,
            isMobileApp = false,
            isMobileWeb = false,
        )
    }

    private fun usd(amountCents: Long): FaireMoney = FaireMoney(amountCents = amountCents, currency = "USD")

    private fun tier(freeShipping: Boolean, freeShippingMinimum: FaireMoney?): BrandPromoBannerTier {
        return BrandPromoBannerTier(freeShipping = freeShipping, freeShippingMinimum = freeShippingMinimum)
    }

    private fun faireFundedPromo(promoType: PromoType, freeShipping: Boolean = true): FaireFundedPromo {
        return FaireFundedPromo(freeShipping = freeShipping, promoType = promoType)
    }

    enum class Platform { WEB, MOBILE_WEB, MOBILE_APP }

    companion object {
        private const val OPENING_ORDER_DISCOUNT_BPS = 10_00

        @JvmStatic
        fun insiderPdpBannerStyleCases(): List<Arguments> {
            val unenrolled = listOf(InsiderMembershipState.ELIGIBLE, InsiderMembershipState.CHURNED, InsiderMembershipState.PAUSED)
            val enrolled = listOf(InsiderMembershipState.ACTIVE, InsiderMembershipState.UNPAID)
            return unenrolled.flatMap { state ->
                listOf(
                    Arguments.of(state, Platform.WEB, OPENING_ORDER_DISCOUNT_BPS, Style.PROMO),
                    Arguments.of(state, Platform.WEB, null, Style.REGULAR),
                    Arguments.of(state, Platform.MOBILE_WEB, OPENING_ORDER_DISCOUNT_BPS, Style.REGULAR),
                    Arguments.of(state, Platform.MOBILE_APP, OPENING_ORDER_DISCOUNT_BPS, Style.REGULAR),
                )
            } + enrolled.flatMap { state ->
                listOf(
                    Arguments.of(state, Platform.WEB, null, Style.PROMO),
                    Arguments.of(state, Platform.MOBILE_WEB, null, null),
                    Arguments.of(state, Platform.MOBILE_APP, null, Style.REGULAR),
                )
            } + Platform.entries.map { platform ->
                Arguments.of(InsiderMembershipState.NOT_ELIGIBLE, platform, null, null)
            }
        }
    }
}
