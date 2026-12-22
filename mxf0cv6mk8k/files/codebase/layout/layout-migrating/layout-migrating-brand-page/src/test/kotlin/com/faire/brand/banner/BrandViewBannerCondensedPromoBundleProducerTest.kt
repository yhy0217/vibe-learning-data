package com.faire.brand.banner

import com.faire.brand.BrandPageCondensedPromoBundle
import com.faire.brand.BrandPageCondensedPromoInputsBuilder
import com.faire.brand.BrandPageFreeShippingData
import com.faire.brand.promos.BrandPromoStringCalculator
import com.faire.brand.promos.FaireFundedPromo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.SessionData
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_DISCOUNT_BPS
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireFundedPromo.PromoType.NEW_ARRIVALS_FREE_SHIPPING
import com.faire.proto.data.Retailer
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.settings.BrandViewSetting.BRAND_PAGE_HEADER_OPTIMIZATION_XP_260310
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting.EXCLUDE_GFS_FROM_FREE_SHIPPING_DEDUP_261020
import com.faire.shipments.FreeShippingReasonAndInfo
import com.faire.shipments.FreeShippingService
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandViewBannerCondensedPromoBundleProducerTest {
    private val settings: Settings = mockk()
    private val condensedPromoInputsBuilder: BrandPageCondensedPromoInputsBuilder = mockk()
    private val freeShippingService: FreeShippingService = mockk()

    private val producer = BrandViewBannerCondensedPromoBundleProducer(
        settings = settings,
        brandPageCondensedPromoInputsBuilder = condensedPromoInputsBuilder,
        freeShippingService = freeShippingService,
    )

    private val brandToken = Token.generate<BRAND>()
    private val brand = Brand(token = brandToken.id, name = "Test Brand")
    private val retailer = Retailer(token = Token.generate<RETAILER>().id)
    private val retailerSessionData = FakeRetailerSessionData(Token.generate<RETAILER>())

    private val freeShippingData = BrandPageFreeShippingData(
        hasFaireDirect = false,
        appendFreeShippingThresholdToMessage = false,
        freeShippingInfo = null,
    )

    @BeforeEach
    fun setUp() {
        // Default the experiment off for every session; the filtering tests override the retailer session as needed.
        // The producer reads this setting both for insider-benefit filtering and for marketHeaderStringsEnabled, and
        // the logged-out test drives a different session instance, so match any session here.
        every { settings.get(any<SessionData>(), BRAND_PAGE_HEADER_OPTIMIZATION_XP_260310) } returns false
        every { settings.get(EXCLUDE_GFS_FROM_FREE_SHIPPING_DEDUP_261020) } returns false
        every { freeShippingService.wouldApplyFreeShippingDedup(any(), any()) } returns false
        every { freeShippingService.getFreeShippingReason(any(), any()) } returns mapOf()
        every { freeShippingService.getFreeShippingReasonPreferringBrandPromosForNonInsiders(any(), any()) } returns
            mapOf()
    }

    @Test
    fun `returns exactly the bundle that build returns`() {
        val expectedBundle = freshBundle()
        every {
            condensedPromoInputsBuilder.build(
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                appendGuaranteedFreeShippingPromoCard = true,
            )
        } returns expectedBundle

        assertThat(produce(applicableMembershipBenefits = null)).isSameAs(expectedBundle)
    }

    @Test
    fun `passes marketHeaderStringsEnabled as false when the header optimization experiment is off`() {
        // setUp defaults the experiment off. The producer mirrors the legacy fetcher by reading the setting per
        // session, so the value must follow the experiment rather than being hardcoded (matters for shadow-read parity).
        // Distinct bundles per flag make the producer's choice observable purely through its return value.
        val marketOffBundle = freshBundle()
        val marketOnBundle = freshBundle()
        every {
            condensedPromoInputsBuilder.build(
                any(),
                any(),
                any(),
                any(),
                any(),
                marketHeaderStringsEnabled = false,
                hasInsiderFreeShippingOverride = any(),
                appendGuaranteedFreeShippingPromoCard = true,
            )
        } returns marketOffBundle
        every {
            condensedPromoInputsBuilder.build(
                any(),
                any(),
                any(),
                any(),
                any(),
                marketHeaderStringsEnabled = true,
                hasInsiderFreeShippingOverride = any(),
                appendGuaranteedFreeShippingPromoCard = true,
            )
        } returns marketOnBundle

        assertThat(produce(applicableMembershipBenefits = null)).isSameAs(marketOffBundle)
    }

    @Test
    fun `passes marketHeaderStringsEnabled as true when the header optimization experiment is on`() {
        every { settings.get(retailerSessionData, BRAND_PAGE_HEADER_OPTIMIZATION_XP_260310) } returns true
        val marketOffBundle = freshBundle()
        val marketOnBundle = freshBundle()
        every {
            condensedPromoInputsBuilder.build(
                any(),
                any(),
                any(),
                any(),
                any(),
                marketHeaderStringsEnabled = false,
                hasInsiderFreeShippingOverride = any(),
                appendGuaranteedFreeShippingPromoCard = true,
            )
        } returns marketOffBundle
        every {
            condensedPromoInputsBuilder.build(
                any(),
                any(),
                any(),
                any(),
                any(),
                marketHeaderStringsEnabled = true,
                hasInsiderFreeShippingOverride = any(),
                appendGuaranteedFreeShippingPromoCard = true,
            )
        } returns marketOnBundle

        assertThat(produce(applicableMembershipBenefits = null)).isSameAs(marketOnBundle)
    }

    @Test
    fun `threads brand, retailer, faireFundedPromos and freeShippingData through to build`() {
        val faireFundedPromos = listOf(FaireFundedPromo(promoType = NEW_ARRIVALS_FREE_SHIPPING))
        val threadedBundle = freshBundle()
        // Stub only the exact expected call: if the producer threads any of these args incorrectly, no stub matches and
        // the call fails, so a passing assertion proves every arg was forwarded.
        every {
            condensedPromoInputsBuilder.build(
                brand = brand,
                retailer = retailer,
                freeShippingData = freeShippingData,
                insiderBrandBenefits = any(),
                faireFundedPromos = faireFundedPromos,
                marketHeaderStringsEnabled = any(),
                hasInsiderFreeShippingOverride = any(),
                appendGuaranteedFreeShippingPromoCard = true,
            )
        } returns threadedBundle

        assertThat(produce(faireFundedPromos = faireFundedPromos, applicableMembershipBenefits = null))
            .isSameAs(threadedBundle)
    }

    @Test
    fun `passes hideFaireFundedFreeShipping to build based on the dedup decision when insider wins`() {
        // Candidate + dedup enabled + Insider is the free-shipping winner => the resolver hides Faire-funded free
        // shipping, and the producer must forward that to build. Distinct bundles per flag value make the choice
        // observable purely through the return value.
        every { freeShippingService.wouldApplyFreeShippingDedup(brand = brand, retailer = retailer) } returns true
        every {
            freeShippingService.getFreeShippingReasonPreferringBrandPromosForNonInsiders(retailer, setOf(brand))
        } returns mapOf(
            brandToken to FreeShippingReasonAndInfo(CoreInsiderBenefitService.ALL_INSIDER_FREE_SHIPPING_REASONS.first()),
        )

        val hiddenBundle = freshBundle()
        val shownBundle = freshBundle()
        every {
            condensedPromoInputsBuilder.build(
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                hideFaireFundedFreeShipping = true,
                appendGuaranteedFreeShippingPromoCard = true,
            )
        } returns hiddenBundle
        every {
            condensedPromoInputsBuilder.build(
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                hideFaireFundedFreeShipping = false,
                appendGuaranteedFreeShippingPromoCard = true,
            )
        } returns shownBundle

        assertThat(produce(applicableMembershipBenefits = null)).isSameAs(hiddenBundle)
    }

    @Test
    fun `passes empty insiderBrandBenefits when applicableMembershipBenefits is null`() {
        val emptyBenefitsBundle = freshBundle()
        every {
            condensedPromoInputsBuilder.build(
                any(),
                any(),
                any(),
                insiderBrandBenefits = mapOf(),
                faireFundedPromos = any(),
                marketHeaderStringsEnabled = any(),
                hasInsiderFreeShippingOverride = any(),
                appendGuaranteedFreeShippingPromoCard = true,
            )
        } returns emptyBenefitsBundle

        assertThat(produce(applicableMembershipBenefits = null)).isSameAs(emptyBenefitsBundle)
    }

    @Test
    fun `passes brand benefits when benefits include an allowed type`() {
        every { settings.get(retailerSessionData, BRAND_PAGE_HEADER_OPTIMIZATION_XP_260310) } returns true
        val benefits = ApplicableMembershipBenefits(benefits = listOf(INSIDER_DISCOUNT_BPS))
        val bundles = stubBenefitBundles(benefits)

        assertThat(produce(applicableMembershipBenefits = benefits)).isSameAs(bundles.kept)
    }

    @Test
    fun `passes brand benefits when experiment is off even if no allowed benefit type`() {
        val benefits = ApplicableMembershipBenefits(benefits = listOf(INSIDER_FREE_SHIPPING))
        val bundles = stubBenefitBundles(benefits)

        assertThat(produce(applicableMembershipBenefits = benefits)).isSameAs(bundles.kept)
    }

    @Test
    fun `passes brand benefits when there is no retailer session even if no allowed benefit type`() {
        val benefits = ApplicableMembershipBenefits(benefits = listOf(INSIDER_FREE_SHIPPING))
        val bundles = stubBenefitBundles(benefits)

        assertThat(produce(sessionData = FakeLoggedOutSessionData, applicableMembershipBenefits = benefits))
            .isSameAs(bundles.kept)
    }

    @Test
    fun `filters insider benefits to empty when retailer session present, no allowed benefit type, and experiment on`() {
        every { settings.get(retailerSessionData, BRAND_PAGE_HEADER_OPTIMIZATION_XP_260310) } returns true
        val benefits = ApplicableMembershipBenefits(benefits = listOf(INSIDER_FREE_SHIPPING))
        val bundles = stubBenefitBundles(benefits)

        assertThat(produce(applicableMembershipBenefits = benefits)).isSameAs(bundles.filtered)
    }

    @Test
    fun `filters insider benefits to empty when the benefits list is empty and experiment on`() {
        // `none {}` over an empty benefits list is true, so the filter treats "no benefits" the same as "no allowed
        // benefit type" and drops them.
        every { settings.get(retailerSessionData, BRAND_PAGE_HEADER_OPTIMIZATION_XP_260310) } returns true
        val benefits = ApplicableMembershipBenefits(benefits = listOf())
        val bundles = stubBenefitBundles(benefits)

        assertThat(produce(applicableMembershipBenefits = benefits)).isSameAs(bundles.filtered)
    }

    @Test
    fun `passes brand benefits when an allowed type is present alongside a disallowed type and experiment on`() {
        // Mixed benefits: because one allowed type is present, `none { it in allowed }` is false, so the promo is kept
        // even with the experiment on.
        every { settings.get(retailerSessionData, BRAND_PAGE_HEADER_OPTIMIZATION_XP_260310) } returns true
        val benefits = ApplicableMembershipBenefits(benefits = listOf(INSIDER_FREE_SHIPPING, INSIDER_DISCOUNT_BPS))
        val bundles = stubBenefitBundles(benefits)

        assertThat(produce(applicableMembershipBenefits = benefits)).isSameAs(bundles.kept)
    }

    /**
     * Stubs [BrandPageCondensedPromoInputsBuilder.build] to return distinct bundles depending on whether the producer
     * forwards the benefits ([BenefitBundles.kept]) or drops them ([BenefitBundles.filtered]). The two matchers are
     * mutually exclusive, so the bundle that comes back reveals which branch the producer took — no argument capture.
     */
    private fun stubBenefitBundles(benefits: ApplicableMembershipBenefits): BenefitBundles {
        val bundles = BenefitBundles(kept = freshBundle(), filtered = freshBundle())
        every {
            condensedPromoInputsBuilder.build(
                any(),
                any(),
                any(),
                insiderBrandBenefits = mapOf(brandToken to benefits),
                faireFundedPromos = any(),
                marketHeaderStringsEnabled = any(),
                hasInsiderFreeShippingOverride = any(),
                appendGuaranteedFreeShippingPromoCard = true,
            )
        } returns bundles.kept
        every {
            condensedPromoInputsBuilder.build(
                any(),
                any(),
                any(),
                insiderBrandBenefits = mapOf(),
                faireFundedPromos = any(),
                marketHeaderStringsEnabled = any(),
                hasInsiderFreeShippingOverride = any(),
                appendGuaranteedFreeShippingPromoCard = true,
            )
        } returns bundles.filtered
        return bundles
    }

    private fun freshBundle(): BrandPageCondensedPromoBundle = BrandPageCondensedPromoBundle(
        condensedResults = BrandPromoStringCalculator.BrandPromoDisplayResults(
            promoDisplayInfos = listOf(),
            evergreenFreeShippingDisplayInfo = null,
        ),
        guaranteedFreeShippingBanner = null,
    )

    private data class BenefitBundles(
        val kept: BrandPageCondensedPromoBundle,
        val filtered: BrandPageCondensedPromoBundle,
    )

    private fun produce(
        sessionData: SessionData = retailerSessionData,
        faireFundedPromos: List<FaireFundedPromo> = listOf(),
        applicableMembershipBenefits: ApplicableMembershipBenefits?,
    ): BrandPageCondensedPromoBundle {
        return producer.produce(
            brand = brand,
            sessionData = sessionData,
            retailer = retailer,
            freeShippingData = freeShippingData,
            faireFundedPromos = faireFundedPromos,
            applicableMembershipBenefits = applicableMembershipBenefits,
        )
    }
}
