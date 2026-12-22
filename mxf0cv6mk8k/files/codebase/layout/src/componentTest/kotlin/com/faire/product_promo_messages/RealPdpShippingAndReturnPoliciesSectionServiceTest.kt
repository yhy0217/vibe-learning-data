package com.faire.product_promo_messages

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.RequestInformation
import com.faire.direct.FaireDirectBenefitsFetcher
import com.faire.layout.LayoutComponentTestModule
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.Brand
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Style
import com.faire.proto.data.InformationMessage.Type.INSIDER_UNDER_THRESHOLD
import com.faire.proto.data.InformationMessage.Type.INSIDER_UPSELL
import com.faire.proto.data.InformationMessage.Type.TERMS_AND_FREE_RETURNS_ON_FIRST_ORDER
import com.faire.proto.data.InsiderLabel
import com.faire.proto.data.Membership
import com.faire.proto.data.ProductPromoMessagesResponse
import com.faire.proto.data.Retailer
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderBrandLabelBuilder
import com.faire.retailers.insider.CoreInsiderBrandLabelBuilder.Companion.InsiderBenefitsWithLabel
import com.faire.shipments.FreeShippingReasonAndInfo
import com.faire.shipments.FreeShippingService
import io.mockk.every
import io.mockk.mockk
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PROMOS)
internal class RealPdpShippingAndReturnPoliciesSectionServiceTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(LayoutComponentTestModule(installSettingsModules = true))
        }
    }

    private val insiderBrandLabelBuilder = mockk<CoreInsiderBrandLabelBuilder>()
    private val insiderBenefitService = mockk<CoreInsiderBenefitService>()
    private val faireDirectBenefitsFetcher = mockk<FaireDirectBenefitsFetcher>()
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val freeShippingService = mockk<FreeShippingService>()

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val brand = Brand(
        token = brandToken.id,
        name = "Test Brand",
        fulfilledByFaireStatus = FulfilledByFaireStatusType.NOT_ENROLLED,
    )
    private val activeInsiderRetailer = baseRetailer(
        memberships = listOf(Membership(type = Membership.Type.SELECT, active = true)),
    )
    private val eligibleNonEnrolledRetailer = baseRetailer()
    private val insiderLabel = InsiderLabel(text = "Free shipping with Insider")
    private val insiderBanner = InformationMessage(
        type = INSIDER_UNDER_THRESHOLD,
        text = "Free shipping with Insider",
        style = Style.REGULAR,
    )

    /**
     * Mirrors what `RealCoreInsiderBrandLabelBuilder.getProductPageTrialNuxLabel` returns: an INSIDER_UPSELL
     * message. That type is itself in INSIDER_PROMO_MESSAGE_TYPES, so the banner only survives because it is
     * appended after filtering rather than passing through it.
     */
    private val trialNuxBanner = InformationMessage(
        type = INSIDER_UPSELL,
        text = "3 days left in your Insider trial",
        style = Style.REGULAR,
        position = InformationMessage.Position.BOTTOM,
    )

    private val sectionService by lazy {
        RealPdpShippingAndReturnPoliciesSectionService(
            actionScopedRequestInformation = actionScopedRequestInformation,
            insiderBenefitService = insiderBenefitService,
            insiderBrandLabelBuilder = insiderBrandLabelBuilder,
            faireDirectBenefitsFetcher = faireDirectBenefitsFetcher,
            freeShippingService = freeShippingService,
        )
    }

    @BeforeEach
    fun setUp() {
        every { actionScopedRequestInformation.getIfInScope() } returns null
        every { insiderBenefitService.getBenefitsByBrands(any(), any()) } returns
            mapOf(brandToken to ApplicableMembershipBenefits())
        every { faireDirectBenefitsFetcher.hasFaireDirectFreeShippingWithBrand(any(), any()) } returns false
        every { insiderBrandLabelBuilder.getProductPageLabels(any(), any(), any(), any(), any()) } returns
            mapOf(brandToken to InsiderBenefitsWithLabel(ApplicableMembershipBenefits(), insiderLabel))
        every { insiderBrandLabelBuilder.buildProductPageTrialNuxBanner(any(), any(), any()) } returns null
        every { freeShippingService.wouldApplyFreeShippingDedup(any(), any<Brand>()) } returns false
        every { freeShippingService.getFreeShippingReason(any(), any()) } returns mapOf()
        every { freeShippingService.getFreeShippingReasonPreferringBrandPromosForNonInsiders(any(), any()) } returns mapOf()
    }

    @Test
    fun `eligible non-enrolled retailer shows insider banner in promoMessages`() {
        stubBothOffers(eligibleNonEnrolledRetailer)

        val result = generateResponse(eligibleNonEnrolledRetailer, promoMessages = listOf(insiderBanner))

        assertThat(result.promoMessages.map { it.type }).contains(INSIDER_UNDER_THRESHOLD)
        assertThat(result.insiderLabel).isNull()
    }

    @Test
    fun `eligible non-enrolled retailer keeps insider banner in promoMessages regardless of dedup outcome`() {
        stubBothOffers(eligibleNonEnrolledRetailer)
        every { freeShippingService.getFreeShippingReason(eligibleNonEnrolledRetailer, setOf(brand)) } returns
            mapOf(brandToken to FreeShippingReasonAndInfo(FreeShippingReason.BRAND_DISCOUNT))

        val result = generateResponse(eligibleNonEnrolledRetailer, promoMessages = listOf(insiderBanner))

        assertThat(result.promoMessages.map { it.type }).contains(INSIDER_UNDER_THRESHOLD)
        assertThat(result.insiderLabel).isNull()
    }

    @Test
    fun `eligible non-enrolled retailer keeps insider banner when Insider wins`() {
        stubBothOffers(eligibleNonEnrolledRetailer)
        every { freeShippingService.getFreeShippingReason(eligibleNonEnrolledRetailer, setOf(brand)) } returns
            mapOf(brandToken to FreeShippingReasonAndInfo(FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING))
        every {
            freeShippingService.getFreeShippingReasonPreferringBrandPromosForNonInsiders(
                eligibleNonEnrolledRetailer,
                setOf(brand),
            )
        } returns mapOf(brandToken to FreeShippingReasonAndInfo(FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING))

        val result = generateResponse(eligibleNonEnrolledRetailer, promoMessages = listOf(insiderBanner))

        assertThat(result.promoMessages.map { it.type }).contains(INSIDER_UNDER_THRESHOLD)
        assertThat(result.insiderLabel).isNull()
    }

    @Test
    fun `enrolled Insider never returns insider banner in promoMessages`() {
        stubBothOffers(activeInsiderRetailer)
        every { freeShippingService.getFreeShippingReason(activeInsiderRetailer, setOf(brand)) } returns
            mapOf(brandToken to FreeShippingReasonAndInfo(FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING))

        val result = generateResponse(activeInsiderRetailer, promoMessages = listOf(insiderBanner))

        assertThat(result.promoMessages.map { it.type }).doesNotContain(INSIDER_UNDER_THRESHOLD)
        assertThat(result.insiderLabel).isEqualTo(insiderLabel)
    }

    @Test
    fun `enrolled Insider suppresses insiderLabel when brand wins`() {
        stubBothOffers(activeInsiderRetailer)
        every { freeShippingService.getFreeShippingReason(activeInsiderRetailer, setOf(brand)) } returns
            mapOf(brandToken to FreeShippingReasonAndInfo(FreeShippingReason.BRAND_DISCOUNT))

        val result = generateResponse(activeInsiderRetailer, promoMessages = listOf())

        assertThat(result.insiderLabel).isNull()
    }

    @Test
    fun `enrolled Insider keeps insiderLabel when Insider wins`() {
        stubBothOffers(activeInsiderRetailer)
        every { freeShippingService.getFreeShippingReason(activeInsiderRetailer, setOf(brand)) } returns
            mapOf(brandToken to FreeShippingReasonAndInfo(FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING))

        val result = generateResponse(activeInsiderRetailer, promoMessages = listOf())

        assertThat(result.insiderLabel).isEqualTo(insiderLabel)
    }

    /**
     * The trial-NUX banner is appended after filtering, so it survives even though its own INSIDER_UPSELL type is
     * one of the types the trial banner causes to be filtered out. A refactor that folded the banner into the
     * filtered list instead would drop it silently.
     */
    @Test
    fun `the trial NUX banner replaces incoming insider messages rather than joining them`() {
        stubBothOffers(eligibleNonEnrolledRetailer)
        every { insiderBrandLabelBuilder.buildProductPageTrialNuxBanner(any(), any(), any()) } returns trialNuxBanner

        val result = generateResponse(eligibleNonEnrolledRetailer, promoMessages = listOf(insiderBanner))

        assertThat(result.promoMessages).containsExactly(trialNuxBanner)
        assertThat(result.promoMessages.map { it.type }).doesNotContain(INSIDER_UNDER_THRESHOLD)
    }

    /**
     * The feature spec makes the insider label and the trial-NUX banner mutually exclusive per response. The
     * enrolled-Insider case is the one that can regress, since that retailer would otherwise get a label.
     */
    @Test
    fun `an enrolled Insider gets no insiderLabel when the trial NUX banner is shown`() {
        stubBothOffers(activeInsiderRetailer)
        every { insiderBrandLabelBuilder.buildProductPageTrialNuxBanner(any(), any(), any()) } returns trialNuxBanner

        val result = generateResponse(activeInsiderRetailer, promoMessages = listOf())

        assertThat(result.insiderLabel).isNull()
        assertThat(result.promoMessages).containsExactly(trialNuxBanner)
    }

    @Test
    fun `the universal terms first-order row reaches the response`() {
        val universalTermsRow = InformationMessage(
            type = TERMS_AND_FREE_RETURNS_ON_FIRST_ORDER,
            text = "90 days to pay and free returns on first order",
            style = Style.REGULAR,
            position = InformationMessage.Position.BOTTOM,
        )

        val result = generateResponse(eligibleNonEnrolledRetailer, promoMessages = listOf(universalTermsRow))

        assertThat(result.promoMessages).containsExactly(universalTermsRow)
    }

    private fun generateResponse(retailer: Retailer, promoMessages: List<InformationMessage>): ProductPromoMessagesResponse =
        sectionService.generateProductPromoMessagesResponse(
            retailer = retailer,
            brand = brand,
            promoMessages = promoMessages,
            importShipmentInfo = null,
            brandMinimum = null,
        )

    private fun stubBothOffers(retailer: Retailer) {
        every { freeShippingService.wouldApplyFreeShippingDedup(retailer, brand) } returns true
        val brandWins = mapOf(brandToken to FreeShippingReasonAndInfo(FreeShippingReason.BRAND_DISCOUNT))
        every { freeShippingService.getFreeShippingReason(retailer, setOf(brand)) } returns brandWins
        every { freeShippingService.getFreeShippingReasonPreferringBrandPromosForNonInsiders(retailer, setOf(brand)) } returns
            brandWins
    }

    private fun baseRetailer(memberships: List<Membership> = listOf()): Retailer = Retailer(
        token = retailerToken.id,
        createdAt = 1_000_000L,
        country = "US",
        currency = "USD",
        memberships = memberships,
    )
}
