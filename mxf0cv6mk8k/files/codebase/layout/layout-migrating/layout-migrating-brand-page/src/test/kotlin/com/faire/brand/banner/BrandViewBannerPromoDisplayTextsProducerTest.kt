package com.faire.brand.banner

import com.faire.brand.BrandViewExclusivityData
import com.faire.brand.promos.CondensedNoActionDisplayInfo
import com.faire.brand.promos.PromoDisplayInfo
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.PromoDisplayText
import com.faire.proto.data.PromoDisplayText.PromoType
import com.faire.proto.data.PromoDisplayText.PromoType.BRAND_PROMOTION
import com.faire.proto.data.PromoDisplayText.PromoType.DELIVERED_DUTIES_PAID
import com.faire.proto.data.PromoDisplayText.PromoType.EXCLUSIVITY
import com.faire.proto.data.PromoDisplayText.PromoType.FAIRE_CREDIT
import com.faire.proto.data.PromoDisplayText.PromoType.FAIRE_LIVE_PROMOTION_EVENT
import com.faire.proto.data.PromoDisplayText.PromoType.INSIDER_ELIGIBLE
import com.faire.proto.data.PromoDisplayText.PromoType.NEXT_ORDER_RETURN_ELIGIBLE
import com.faire.proto.data.PromoDisplayText.PromoType.SAMPLES
import com.faire.proto.data.PromoDisplayText.PromoType.UNIVERSAL_TERMS
import com.faire.proto.data.PromoDisplayText.PromoType.VOLUME_PRICING
import com.faire.proximity_insight.ProximityInsightBannerVisibilityResolver
import com.faire.proximity_insight.ProximityInsightDecision
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val ICON = FaireIcon(type = FaireIcon.Type.TWINKLE)

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandViewBannerPromoDisplayTextsProducerTest {
    private val bannerVisibilityResolver = mockk<ProximityInsightBannerVisibilityResolver>()
    private val producer = BrandViewBannerPromoDisplayTextsProducer(
        proximityInsightBannerVisibilityResolver = bannerVisibilityResolver,
    )

    private val sessionData = mockk<SessionData>()
    private val proximityInsightDecision = ProximityInsightDecision.NOT_EVALUATED

    @BeforeEach
    fun setUp() {
        givenProximityInsightModalWillMakeTheOffer(false)
    }

    @Test
    fun `returns empty list when all inputs are null or empty`() {
        assertThat(produce()).isEmpty()
    }

    @Test
    fun `orders market then volumePricing then brandSpecificCredit then others then samples, insider, exclusivity`() {
        // Unlike the offer-card producer, this producer applies NO banner exclusions, so samples and exclusivity
        // remain in the output.
        val market = noActionInfo("Market promo", FAIRE_LIVE_PROMOTION_EVENT)
        val volumePricing = noActionInfo("Volume pricing", VOLUME_PRICING)
        val brandSpecificCredit = noActionInfo("Faire credit", FAIRE_CREDIT)
        val ddp = noActionInfo("DDP", DELIVERED_DUTIES_PAID)
        val otherBrandPromo = noActionInfo("Brand promo", BRAND_PROMOTION)
        val nextOrderReturnEligible = noActionInfo("Returns", NEXT_ORDER_RETURN_ELIGIBLE)
        val samples = noActionInfo("Samples", SAMPLES)
        val insider = noActionInfo("Insider", INSIDER_ELIGIBLE)
        val exclusivity = noActionInfo("Exclusivity", EXCLUSIVITY)

        val result = produce(
            volumePricing = volumePricing,
            brandSpecificFaireCredits = brandSpecificCredit,
            ddpPromo = ddp,
            nextOrderReturnEligible = nextOrderReturnEligible,
            brandPromos = listOf(market, otherBrandPromo),
            brandSamples = samples,
            insiderPromo = insider,
            exclusivityData = exclusivityDataWith(exclusivity),
        )

        assertThat(result.map { it.title })
            .containsExactly(
                "Market promo",
                "Volume pricing",
                "Faire credit",
                "DDP",
                "Brand promo",
                "Returns",
                "Samples",
                "Insider",
                "Exclusivity",
            )
    }

    @Test
    fun `ranks the ddp promo above the insider promo`() {
        val ddp = noActionInfo("DDP", DELIVERED_DUTIES_PAID)
        val insider = noActionInfo("Insider", INSIDER_ELIGIBLE)

        val result = produce(ddpPromo = ddp, insiderPromo = insider)

        assertThat(result.map { it.title }).containsExactly("DDP", "Insider")
    }

    @Test
    fun `ranks the universal terms promo after insider and before exclusivity`() {
        val result = produce(
            brandSamples = noActionInfo("Samples", SAMPLES),
            insiderPromo = noActionInfo("Insider", INSIDER_ELIGIBLE),
            universalTermsPromo = noActionInfo("Universal terms", UNIVERSAL_TERMS),
            exclusivityData = exclusivityDataWith(noActionInfo("Exclusivity", EXCLUSIVITY)),
        )

        assertThat(result.map { it.title }).containsExactly("Samples", "Insider", "Universal terms", "Exclusivity")
    }

    @Test
    fun `keeps only the first volume pricing entry when brandPromos also contains a volume pricing entry`() {
        val volumePricing = noActionInfo("Primary volume pricing", VOLUME_PRICING)
        val duplicateVolumePricingInBrandPromos = noActionInfo("Duplicate volume pricing", VOLUME_PRICING)
        val brandPromo = noActionInfo("Brand promo", BRAND_PROMOTION)

        val result = produce(
            volumePricing = volumePricing,
            brandPromos = listOf(duplicateVolumePricingInBrandPromos, brandPromo),
        )

        assertThat(result.map { it.title }).containsExactly("Primary volume pricing", "Brand promo")
    }

    @Test
    fun `keeps only the first brand specific credit entry when brandPromos also contains a faire credit entry`() {
        val brandSpecificCredit = noActionInfo("Primary faire credit", FAIRE_CREDIT)
        val duplicateCreditInBrandPromos = noActionInfo("Duplicate faire credit", FAIRE_CREDIT)
        val brandPromo = noActionInfo("Brand promo", BRAND_PROMOTION)

        val result = produce(
            brandSpecificFaireCredits = brandSpecificCredit,
            brandPromos = listOf(duplicateCreditInBrandPromos, brandPromo),
        )

        assertThat(result.map { it.title }).containsExactly("Primary faire credit", "Brand promo")
    }

    /**
     * The exclusivity card is the only one the proximity insight modal can make redundant, so it is the only one
     * this may remove; a viewer who loses their whole promo row to a modal that mentions one of them is worse off.
     */
    @Test
    fun `drops only the exclusivity promo card when the proximity insight modal will make the same offer`() {
        givenProximityInsightModalWillMakeTheOffer(true)
        val samples = noActionInfo("Samples", SAMPLES)
        val insider = noActionInfo("Insider", INSIDER_ELIGIBLE)
        val brandPromo = noActionInfo("Brand promo", BRAND_PROMOTION)

        val result = produce(
            brandPromos = listOf(brandPromo),
            brandSamples = samples,
            insiderPromo = insider,
            exclusivityData = exclusivityDataWith(noActionInfo("Exclusivity", EXCLUSIVITY)),
        )

        assertThat(result.map { it.title }).containsExactly("Brand promo", "Samples", "Insider")
    }

    /**
     * A viewer whose agreement state puts a different exclusivity card on the page keeps it. The gate suppresses the
     * proximity insight decision outright for those states, so the modal never offers an agreement to replace it.
     */
    @Test
    fun `keeps the exclusivity promo card when the proximity insight modal will stay silent about exclusivity`() {
        val result = produce(
            exclusivityData = exclusivityDataWith(noActionInfo("Exclusivity: Pending", EXCLUSIVITY)),
        )

        assertThat(result.map { it.title }).containsExactly("Exclusivity: Pending")
    }

    private fun givenProximityInsightModalWillMakeTheOffer(willMakeTheOffer: Boolean) {
        every {
            bannerVisibilityResolver.shouldShowBanner(proximityInsightDecision, sessionData)
        } returns willMakeTheOffer
    }

    private fun noActionInfo(title: String, type: PromoType): PromoDisplayInfo {
        return CondensedNoActionDisplayInfo(
            title = title,
            type = type,
            icon = ICON,
        )
    }

    private fun exclusivityDataWith(promoCard: PromoDisplayInfo): BrandViewExclusivityData {
        return BrandViewExclusivityData(
            promoCard = promoCard,
            brandInfoCtaText = null,
            brandInfoCtaLink = null,
        )
    }

    private fun produce(
        volumePricing: PromoDisplayInfo? = null,
        brandSpecificFaireCredits: PromoDisplayInfo? = null,
        faireSourceBanner: PromoDisplayInfo? = null,
        ddpPromo: PromoDisplayInfo? = null,
        nextOrderReturnEligible: PromoDisplayInfo? = null,
        brandPromos: List<PromoDisplayInfo> = listOf(),
        brandSamples: PromoDisplayInfo? = null,
        insiderPromo: PromoDisplayInfo? = null,
        universalTermsPromo: PromoDisplayInfo? = null,
        exclusivityData: BrandViewExclusivityData? = null,
    ): List<PromoDisplayText> {
        return producer.produce(
            volumePricing = volumePricing,
            brandSpecificFaireCredits = brandSpecificFaireCredits,
            faireSourceBanner = faireSourceBanner,
            ddpPromo = ddpPromo,
            nextOrderReturnEligible = nextOrderReturnEligible,
            brandPromos = brandPromos,
            brandSamples = brandSamples,
            insiderPromo = insiderPromo,
            universalTermsPromo = universalTermsPromo,
            exclusivityData = exclusivityData,
            proximityInsightDecision = proximityInsightDecision,
            sessionData = sessionData,
        )
    }
}
