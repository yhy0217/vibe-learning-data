package com.faire.carts.nudges

import com.faire.carts.ApplicableMembershipBenefitsFixture
import com.faire.carts.BrandStatsFixture
import com.faire.carts.CartBrandFixture
import com.faire.carts.CartRetailerFixture
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.producers.DdpAdjustedApplicableBenefitsByBrandProducer
import com.faire.carts.producers.DdpWhitelistedByBrandTokenProducer
import com.faire.carts.producers.FaireSourceInsiderInformationMessageProducer
import com.faire.carts.producers.HasInsiderWaivingThresholdOfferProducer
import com.faire.carts.producers.IsEligibleForInsiderTrackingProducer
import com.faire.carts.producers.RetailerProducer
import com.faire.carts.v2.CartRetailer
import com.faire.carts.v2.InsiderInformationMessageGenerator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.SessionData
import com.faire.fbf.faire_source.FaireSourceMinimumOrderAmountResolver
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.Brand
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Type.INSIDER_UPSELL
import com.faire.proto.data.InsiderLabel
import com.faire.proto.data.Membership
import com.faire.retailers.free_shipping.FreeShippingChecker
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderEligibilityService
import com.faire.retailers.insider.LeanMembership
import com.faire.shipments.BrandCartAmounts
import com.faire.shipments.FreeShippingService
import com.faire.shipments.faireFundedGuaranteedShipping.FaireFundedGuaranteedShippingEligibilityChecker
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class FaireSourceInsiderMessagingHelperUnitTest {
    private val insiderBenefitService = mockk<CoreInsiderBenefitService>()
    private val insiderEligibilityService = mockk<CoreInsiderEligibilityService>(relaxed = true)
    private val insiderInformationMessageGenerator = mockk<InsiderInformationMessageGenerator>()
    private val freeShippingChecker = mockk<FreeShippingChecker>()
    private val faireSourceMinimumOrderAmountResolver = mockk<FaireSourceMinimumOrderAmountResolver>()
    private val faireFundedGuaranteedShippingEligibilityChecker =
        mockk<FaireFundedGuaranteedShippingEligibilityChecker>()
    private val freeShippingService = mockk<FreeShippingService>()
    private val hasInsiderWaivingThresholdOfferProducer = mockk<HasInsiderWaivingThresholdOfferProducer>()
    private val ddpWhitelistedByBrandTokenProducer = mockk<DdpWhitelistedByBrandTokenProducer>()

    private val faireSourceInsiderInformationMessageProducer = FaireSourceInsiderInformationMessageProducer(
        insiderInformationMessageGenerator = insiderInformationMessageGenerator,
        freeShippingChecker = freeShippingChecker,
        faireSourceMinimumOrderAmountResolver = faireSourceMinimumOrderAmountResolver,
        faireFundedGuaranteedShippingEligibilityChecker = faireFundedGuaranteedShippingEligibilityChecker,
        freeShippingService = freeShippingService,
    )

    private val helper = FaireSourceInsiderMessagingHelper(
        insiderBenefitService = insiderBenefitService,
        insiderEligibilityService = insiderEligibilityService,
        faireSourceInsiderInformationMessageProducer = faireSourceInsiderInformationMessageProducer,
        retailerProducer = RetailerProducer(),
        hasInsiderWaivingThresholdOfferProducer = hasInsiderWaivingThresholdOfferProducer,
        isEligibleForInsiderTrackingProducer = IsEligibleForInsiderTrackingProducer(),
        ddpWhitelistedByBrandTokenProducer = ddpWhitelistedByBrandTokenProducer,
        ddpAdjustedApplicableBenefitsByBrandProducer = DdpAdjustedApplicableBenefitsByBrandProducer(),
    )

    private val brandToken = Token.generate<BRAND>()
    private val brands = mapOf(brandToken to CartBrandFixture.create(token = brandToken))
    private val brandStats = mapOf(
        brandToken to BrandStatsFixture.create(
            brandToken = brandToken,
            itemTotal = moneyOf(75_00L, CurrencyUnit.USD),
        ),
    )
    private val benefitsByBrand = mapOf(brandToken to ApplicableMembershipBenefitsFixture.create())
    private val upsellMessage = InformationMessage(
        text = "Join Insider",
        label = "Insider benefits",
        type = INSIDER_UPSELL,
    )
    private val validatedGetCartRequest = mockk<ValidatedGetCartRequest> {
        every { isSideCart } returns false
    }
    private val sessionData = mockk<SessionData>(relaxed = true)

    @BeforeEach
    fun setUp() {
        val faireSourceMinimumUsd = moneyOf(50_00L, CurrencyUnit.USD)
        every { faireSourceMinimumOrderAmountResolver.getFaireSourceMinimumOrderAmount(CurrencyUnit.USD) } returns faireSourceMinimumUsd
        every {
            faireFundedGuaranteedShippingEligibilityChecker
                .isRetailerOnFlatRateFaireFundedGuaranteedShipping(any())
        } returns false
        every { hasInsiderWaivingThresholdOfferProducer.produce(any(), any()) } returns false
        every { freeShippingChecker.hasFaireDirectFreeShippingForBrands(any(), any()) } returns mapOf(brandToken to false)
        every {
            freeShippingService.getBulkFreeShippingReasonsForAmounts(any(), any<Map<Brand, BrandCartAmounts>>())
        } returns mapOf()
        every { ddpWhitelistedByBrandTokenProducer.produces(any()) } returns mapOf(brandToken to false)
        every {
            insiderInformationMessageGenerator.buildAggregatedCartInformationMessage(
                retailer = any(),
                applicableBenefitsByBrand = any(),
                brandDirectFreeShipping = any(),
                aggregateTotal = any(),
                faireSourceMinimumOrderAmount = any(),
                currencyUnit = any(),
                hasInsiderWaivedThresholdOffer = any(),
            )
        } returns upsellMessage
    }

    @Test
    fun `resolveInsiderMessaging fetches benefits and returns insider label for active members`() {
        val cartRetailer = cartRetailerWithMembership(Membership.State.ACTIVE)
        stubBenefitFetch(cartRetailer, benefitsByBrand)

        val result = helper.resolveInsiderMessaging(
            cartRetailer = cartRetailer,
            sessionData = sessionData,
            brands = brands,
            brandStats = brandStats,
            currencyUnit = CurrencyUnit.USD,
            validatedGetCartRequest = validatedGetCartRequest,
        )

        assertThat(result.insiderLabel).isEqualTo(InsiderLabel(text = "Insider benefits", hasWaivedThreshold = null))
        assertThat(result.insiderInformationMessage).isNull()
    }

    @Test
    fun `resolveInsiderMessaging fetches benefits and returns upsell messaging for eligible members`() {
        val cartRetailer = cartRetailerWithMembership(Membership.State.CANCELED)
        every { insiderEligibilityService.hasEligibleMembership(cartRetailer.token) } returns true
        stubBenefitFetch(cartRetailer, benefitsByBrand)

        val result = helper.resolveInsiderMessaging(
            cartRetailer = cartRetailer,
            sessionData = sessionData,
            brands = brands,
            brandStats = brandStats,
            currencyUnit = CurrencyUnit.USD,
            validatedGetCartRequest = validatedGetCartRequest,
        )

        assertThat(result.insiderInformationMessage).isEqualTo(upsellMessage)
        assertThat(result.insiderLabel).isEqualTo(InsiderLabel(text = "Insider benefits", hasWaivedThreshold = null))
    }

    @Test
    fun `resolveInsiderMessaging does not fetch benefits or return insider label without membership`() {
        val cartRetailer = CartRetailerFixture.create(insiderMemberships = listOf())
        every {
            insiderBenefitService.getBenefitsByBrands(any(), any())
        } throws AssertionError("getBenefitsByBrands should not be called")

        val result = helper.resolveInsiderMessaging(
            cartRetailer = cartRetailer,
            sessionData = sessionData,
            brands = brands,
            brandStats = brandStats,
            currencyUnit = CurrencyUnit.USD,
            validatedGetCartRequest = validatedGetCartRequest,
        )

        assertThat(result.insiderLabel).isNull()
        assertThat(result.insiderInformationMessage).isNull()
    }

    private fun stubBenefitFetch(
        cartRetailer: CartRetailer,
        benefits: Map<Token<BRAND>, ApplicableMembershipBenefits>,
    ) {
        every {
            insiderBenefitService.getBenefitsByBrands(
                retailer = match { it.token == cartRetailer.token },
                brands = listOf(brands.getValue(brandToken).toInsiderBenefitsFetcherBrand()),
            )
        } returns benefits
    }

    private fun cartRetailerWithMembership(state: Membership.State) = CartRetailerFixture.create(
        insiderMemberships = listOf(
            LeanMembership(
                token = Token.generate(),
                state = state,
                active = state == Membership.State.ACTIVE,
                type = Membership.Type.SELECT,
                membershipVersion = 1,
                currentPeriodStartAt = 0,
                currentPeriodEndAt = 0,
                createdAt = 0,
                membershipBenefit = null,
            ),
        ),
    )
}
