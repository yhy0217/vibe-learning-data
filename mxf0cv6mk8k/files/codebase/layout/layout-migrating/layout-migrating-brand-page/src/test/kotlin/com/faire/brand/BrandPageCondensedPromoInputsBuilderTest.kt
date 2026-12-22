package com.faire.brand

import com.faire.brand.promos.BrandPromoStringCalculator
import com.faire.brand.promos.BrandPromoStringCalculator.BrandPromoDisplayResults
import com.faire.brand.promos.CondensedModalActionDisplayInfo
import com.faire.brand.promos.CondensedModalActionDisplayInfo.PromoModalDetails
import com.faire.brand.promos.CondensedNoActionDisplayInfo
import com.faire.brand.promos.PromoDisplayInfo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.LayoutSetting.BRAND_PAGE_GFS_PROMO_CARD_DNH_261027
import com.faire.proto.data.Address
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.PromoDisplayText.PromoType.GUARANTEED_FREE_SHIPPING_THRESHOLD
import com.faire.proto.data.PromoDisplayText.PromoType.INSIDER_UPSELL_LABEL
import com.faire.proto.data.Retailer
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandPageCondensedPromoInputsBuilderTest {
    private val brandPromoStringCalculator = mockk<BrandPromoStringCalculator>()
    private val brandPageFreeShippingDataFetcher = mockk<BrandPageFreeShippingDataFetcher>()
    private val settings = mockk<Settings>()
    private val sessionDataProvider = mockk<SessionDataProvider>(relaxed = true)

    private lateinit var builder: BrandPageCondensedPromoInputsBuilder

    private val brandToken: Token<BRAND> = Token.generate()
    private val brand = Brand(token = brandToken.id, name = "Candle City")
    private val retailer = Retailer(token = Token.generate<RETAILER>().id)
    private val shippingAddress = Address(country = "USA")
    private val freeShippingInfo = BrandPageFreeShippingInfo(freeShippingThreshold = "£200", shippingAddress = shippingAddress)
    private val freeShippingData = BrandPageFreeShippingData(
        hasFaireDirect = false,
        appendFreeShippingThresholdToMessage = false,
        freeShippingInfo = freeShippingInfo,
    )
    private val guaranteedFreeShippingBanner = CondensedModalActionDisplayInfo(
        title = "Free shipping over £200",
        promoModalDetails = PromoModalDetails(title = "Free shipping over £200", description = "...", details = listOf()),
        type = GUARANTEED_FREE_SHIPPING_THRESHOLD,
        ctaText = null,
    )
    private val guaranteedFreeShippingCard = CondensedNoActionDisplayInfo(
        title = "Free shipping over £200",
        type = GUARANTEED_FREE_SHIPPING_THRESHOLD,
        icon = FaireIcon(type = FaireIcon.Type.BOOKMARK_TAG),
    )
    private val retailerSessionData = mockk<RetailerSessionData>()

    @BeforeEach
    fun setUp() {
        builder = BrandPageCondensedPromoInputsBuilder(
            brandPromoStringCalculator = brandPromoStringCalculator,
            brandPageFreeShippingDataFetcher = brandPageFreeShippingDataFetcher,
            settings = settings,
            sessionDataProvider = sessionDataProvider,
        )
        every { sessionDataProvider.get() } returns null
        every {
            brandPageFreeShippingDataFetcher.getFreeShippingPromoDisplayInfo(
                brandName = brand.name!!,
                retailer = retailer,
                freeShippingInfo = freeShippingInfo,
                insiderBrandBenefit = any(),
            )
        } returns guaranteedFreeShippingBanner
    }

    @Test
    fun `build passes the guaranteed free shipping banner computed from the free shipping data to the string calculator`() {
        every { brandPageFreeShippingDataFetcher.getInsiderFreeShipping(brandToken, retailer, any()) } returns false
        val expectedResults = BrandPromoDisplayResults(promoDisplayInfos = listOf(), evergreenFreeShippingDisplayInfo = null)
        every {
            brandPromoStringCalculator.getCondensedBrandPromoDisplayResultsForBrand(
                brand = brand,
                retailer = retailer,
                faireFundedPromos = listOf(),
                hasInsiderFreeShipping = false,
                guaranteedFreeShippingBanner = guaranteedFreeShippingBanner,
                applicableMembershipBenefits = null,
                isBrandPage = true,
                marketHeaderStringsEnabled = false,
                hideFaireFundedFreeShipping = false,
            )
        } returns expectedResults

        val bundle = builder.build(
            brand = brand,
            retailer = retailer,
            freeShippingData = freeShippingData,
            insiderBrandBenefits = mapOf(),
            faireFundedPromos = listOf(),
        )

        assertThat(bundle.guaranteedFreeShippingBanner).isSameAs(guaranteedFreeShippingBanner)
        assertThat(bundle.condensedResults).isSameAs(expectedResults)
    }

    @Test
    fun `build does not compute a guaranteed free shipping banner when there is no freeShippingInfo`() {
        every { sessionDataProvider.get() } returns retailerSessionData
        every { brandPageFreeShippingDataFetcher.getInsiderFreeShipping(brandToken, retailer, any()) } returns false
        val noFreeShippingData = freeShippingData.copy(freeShippingInfo = null)
        val expectedResults = BrandPromoDisplayResults(promoDisplayInfos = listOf(), evergreenFreeShippingDisplayInfo = null)
        every {
            brandPromoStringCalculator.getCondensedBrandPromoDisplayResultsForBrand(
                brand = brand,
                retailer = retailer,
                faireFundedPromos = listOf(),
                hasInsiderFreeShipping = false,
                guaranteedFreeShippingBanner = null,
                applicableMembershipBenefits = null,
                isBrandPage = true,
                marketHeaderStringsEnabled = false,
                hideFaireFundedFreeShipping = false,
            )
        } returns expectedResults

        val bundle = builder.build(
            brand = brand,
            retailer = retailer,
            freeShippingData = noFreeShippingData,
            insiderBrandBenefits = mapOf(),
            faireFundedPromos = listOf(),
            appendGuaranteedFreeShippingPromoCard = true,
        )

        assertThat(bundle.guaranteedFreeShippingBanner).isNull()
    }

    @Test
    fun `build uses hasInsiderFreeShippingOverride instead of asking the fetcher when provided`() {
        // getInsiderFreeShipping is deliberately left unstubbed: if the override didn't short-circuit the elvis
        // operator and the builder called the fetcher instead, this strict mock would throw MockKException.
        val expectedResults = BrandPromoDisplayResults(promoDisplayInfos = listOf(), evergreenFreeShippingDisplayInfo = null)
        every {
            brandPromoStringCalculator.getCondensedBrandPromoDisplayResultsForBrand(
                brand = brand,
                retailer = retailer,
                faireFundedPromos = listOf(),
                hasInsiderFreeShipping = true,
                guaranteedFreeShippingBanner = guaranteedFreeShippingBanner,
                applicableMembershipBenefits = null,
                isBrandPage = true,
                marketHeaderStringsEnabled = false,
                hideFaireFundedFreeShipping = false,
            )
        } returns expectedResults

        val bundle = builder.build(
            brand = brand,
            retailer = retailer,
            freeShippingData = freeShippingData,
            insiderBrandBenefits = mapOf(),
            faireFundedPromos = listOf(),
            hasInsiderFreeShippingOverride = true,
        )

        assertThat(bundle.condensedResults).isSameAs(expectedResults)
    }

    @Test
    fun `computeEvergreenFreeShippingDisplayInfo prefers the calculator's evergreen result over the guaranteed free shipping banner`() {
        every { brandPageFreeShippingDataFetcher.getInsiderFreeShipping(brandToken, retailer, any()) } returns false
        val insiderPromo = CondensedModalActionDisplayInfo(
            title = "Free shipping with Insider",
            promoModalDetails = PromoModalDetails(title = "Free shipping with Insider", description = "...", details = listOf()),
            type = INSIDER_UPSELL_LABEL,
            ctaText = null,
        )
        stubStringCalculator(evergreenFreeShippingDisplayInfo = insiderPromo)

        val result = builder.computeEvergreenFreeShippingDisplayInfo(
            brand = brand,
            retailer = retailer,
            freeShippingData = freeShippingData,
            insiderBrandBenefits = mapOf(),
            faireFundedPromos = listOf(),
        )

        assertThat(result).isSameAs(insiderPromo)
    }

    @Test
    fun `computeEvergreenFreeShippingDisplayInfo falls back to the guaranteed free shipping banner when the calculator has no evergreen result`() {
        every { brandPageFreeShippingDataFetcher.getInsiderFreeShipping(brandToken, retailer, any()) } returns false
        stubStringCalculator(evergreenFreeShippingDisplayInfo = null)

        val result = builder.computeEvergreenFreeShippingDisplayInfo(
            brand = brand,
            retailer = retailer,
            freeShippingData = freeShippingData,
            insiderBrandBenefits = mapOf(),
            faireFundedPromos = listOf(),
        )

        assertThat(result).isSameAs(guaranteedFreeShippingBanner)
    }

    @Test
    fun `computeEvergreenFreeShippingDisplayInfo returns null when neither the calculator nor the fetcher have a promo`() {
        every { brandPageFreeShippingDataFetcher.getInsiderFreeShipping(brandToken, retailer, any()) } returns false
        val noFreeShippingData = freeShippingData.copy(freeShippingInfo = null)
        stubStringCalculator(evergreenFreeShippingDisplayInfo = null)

        val result = builder.computeEvergreenFreeShippingDisplayInfo(
            brand = brand,
            retailer = retailer,
            freeShippingData = noFreeShippingData,
            insiderBrandBenefits = mapOf(),
            faireFundedPromos = listOf(),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `computeEvergreenFreeShippingDisplayInfo does not record the GFS promo card experiment`() {
        every { sessionDataProvider.get() } returns retailerSessionData
        every { brandPageFreeShippingDataFetcher.getInsiderFreeShipping(brandToken, retailer, any()) } returns false
        stubStringCalculator(evergreenFreeShippingDisplayInfo = null)

        val result = builder.computeEvergreenFreeShippingDisplayInfo(
            brand = brand,
            retailer = retailer,
            freeShippingData = freeShippingData,
            insiderBrandBenefits = mapOf(),
            faireFundedPromos = listOf(),
        )

        assertThat(result).isSameAs(guaranteedFreeShippingBanner)
    }

    @Test
    fun `build appends the static GFS card when the experiment is on`() {
        every { sessionDataProvider.get() } returns retailerSessionData
        every { settings.getAndRecordAssignment(retailerSessionData, BRAND_PAGE_GFS_PROMO_CARD_DNH_261027) } returns true
        every { brandPageFreeShippingDataFetcher.getInsiderFreeShipping(brandToken, retailer, any()) } returns false
        every {
            brandPageFreeShippingDataFetcher.getGuaranteedFreeShippingPromoCard(
                retailer = retailer,
                freeShippingInfo = freeShippingInfo,
                insiderBrandBenefit = any(),
            )
        } returns guaranteedFreeShippingCard
        val expectedResults = BrandPromoDisplayResults(
            promoDisplayInfos = listOf(),
            evergreenFreeShippingDisplayInfo = null,
        )
        every {
            brandPromoStringCalculator.getCondensedBrandPromoDisplayResultsForBrand(
                brand = brand,
                retailer = retailer,
                faireFundedPromos = listOf(),
                hasInsiderFreeShipping = false,
                guaranteedFreeShippingBanner = guaranteedFreeShippingBanner,
                applicableMembershipBenefits = null,
                isBrandPage = true,
                marketHeaderStringsEnabled = false,
                hideFaireFundedFreeShipping = false,
            )
        } returns expectedResults

        val bundle = builder.build(
            brand = brand,
            retailer = retailer,
            freeShippingData = freeShippingData,
            insiderBrandBenefits = mapOf(),
            faireFundedPromos = listOf(),
            appendGuaranteedFreeShippingPromoCard = true,
        )

        assertThat(bundle.guaranteedFreeShippingBanner).isSameAs(guaranteedFreeShippingBanner)
        assertThat(bundle.condensedResults.promoDisplayInfos).containsExactly(guaranteedFreeShippingCard)
    }

    @Test
    fun `build does not append the static GFS card when the experiment is off`() {
        every { sessionDataProvider.get() } returns retailerSessionData
        every { settings.getAndRecordAssignment(retailerSessionData, BRAND_PAGE_GFS_PROMO_CARD_DNH_261027) } returns false
        every { brandPageFreeShippingDataFetcher.getInsiderFreeShipping(brandToken, retailer, any()) } returns false
        every {
            brandPageFreeShippingDataFetcher.getGuaranteedFreeShippingPromoCard(
                retailer = retailer,
                freeShippingInfo = freeShippingInfo,
                insiderBrandBenefit = any(),
            )
        } returns guaranteedFreeShippingCard
        val expectedResults = BrandPromoDisplayResults(promoDisplayInfos = listOf(), evergreenFreeShippingDisplayInfo = null)
        every {
            brandPromoStringCalculator.getCondensedBrandPromoDisplayResultsForBrand(
                brand = brand,
                retailer = retailer,
                faireFundedPromos = listOf(),
                hasInsiderFreeShipping = false,
                guaranteedFreeShippingBanner = guaranteedFreeShippingBanner,
                applicableMembershipBenefits = null,
                isBrandPage = true,
                marketHeaderStringsEnabled = false,
                hideFaireFundedFreeShipping = false,
            )
        } returns expectedResults

        val bundle = builder.build(
            brand = brand,
            retailer = retailer,
            freeShippingData = freeShippingData,
            insiderBrandBenefits = mapOf(),
            faireFundedPromos = listOf(),
            appendGuaranteedFreeShippingPromoCard = true,
        )

        assertThat(bundle.condensedResults.promoDisplayInfos).isEmpty()
        assertThat(bundle.guaranteedFreeShippingBanner).isSameAs(guaranteedFreeShippingBanner)
    }

    private fun stubStringCalculator(evergreenFreeShippingDisplayInfo: PromoDisplayInfo?) {
        every {
            brandPromoStringCalculator.getCondensedBrandPromoDisplayResultsForBrand(
                brand = any(),
                retailer = any(),
                faireFundedPromos = any(),
                hasInsiderFreeShipping = any(),
                guaranteedFreeShippingBanner = any(),
                applicableMembershipBenefits = any(),
                isBrandPage = any(),
                marketHeaderStringsEnabled = any(),
                hideFaireFundedFreeShipping = any(),
            )
        } returns BrandPromoDisplayResults(
            promoDisplayInfos = listOf(),
            evergreenFreeShippingDisplayInfo = evergreenFreeShippingDisplayInfo,
        )
    }
}
