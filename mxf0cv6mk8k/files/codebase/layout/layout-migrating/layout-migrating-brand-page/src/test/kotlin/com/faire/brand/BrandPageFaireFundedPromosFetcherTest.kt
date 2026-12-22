package com.faire.brand

import com.faire.address.Country
import com.faire.brand.promos.BrandPromoCollectionFetcher
import com.faire.brand.seams.BrandPageElevateDiscountCandidate
import com.faire.brand.seams.BrandPageFaireFundedPromoData
import com.faire.brand.seams.BrandPageFaireFundedPromoDataLoader
import com.faire.brand.seams.BrandPageNewArrivalsFreeShippingBrandData
import com.faire.brand.seams.BrandPageOffer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.time.TestClock
import com.faire.direct.FaireDirectDiscountBannerStringBuilder
import com.faire.direct.FaireDirectDiscountFormattedStrings
import com.faire.localization.StringTranslator
import com.faire.proto.brand.onboarding.BrandFirstYearValueClassification
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireFundedPromo.PromoType.FAIRE_DIRECT_SIGN_UP_INCENTIVE
import com.faire.proto.data.FaireFundedPromo.PromoType.FAIRE_DIRECT_SIGN_UP_INCENTIVE_WITH_FOI
import com.faire.proto.data.FaireFundedPromo.PromoType.NEW_ARRIVALS_FREE_SHIPPING
import com.faire.proto.data.FaireFundedPromo.PromoType.OPENING_ORDER_DISCOUNT
import com.faire.proto.data.FaireFundedPromo.PromoType.OPEN_CART_FOLLOWUP_INCENTIVE
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Retailer
import com.faire.retailers.offers.opening_order_discount.OpeningOrderDiscountChecker
import com.faire.retailers.offers.opening_order_discount.OpeningOrderDiscountChecker.EligibleDiscountData
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.TimeZone

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandPageFaireFundedPromosFetcherTest {
    private val brandToken: Token<BRAND> = Token.generate()
    private val retailerToken: Token<RETAILER> = Token.generate()
    private val brand = Brand(token = brandToken.id, name = "Candle City")
    private val retailer = Retailer(token = retailerToken.id, country = "USA")

    private val clock = TestClock()
    private val dataLoader = FakeBrandPageFaireFundedPromoDataLoader()
    private val faireDirectDiscountBannerStringBuilder = mockk<FaireDirectDiscountBannerStringBuilder>(relaxed = true)
    private val brandPromoCollectionFetcher = mockk<BrandPromoCollectionFetcher>(relaxed = true)
    private val openingOrderDiscountChecker = mockk<OpeningOrderDiscountChecker>(relaxed = true)
    private val newArrivalsBrandFetcher = mockk<NewArrivalsBrandFetcher>(relaxed = true)
    private val insiderExclusiveBrandFetcher = mockk<InsiderExclusiveBrandFetcher>(relaxed = true)
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()

    private lateinit var fetcher: BrandPageFaireFundedPromosFetcher

    @BeforeEach
    fun setUp() {
        every { actionScopedRequestInformation.getIfInScope() } returns null
        every { newArrivalsBrandFetcher.getNewArrivalBrands() } returns setOf()
        every {
            brandPromoCollectionFetcher.getExposedEligiblePromotionsForBrandAndRetailer(any(), any())
        } returns listOf()
        every { openingOrderDiscountChecker.getEligibleDiscountData(any(), any()) } returns null

        val newArrivalsFreeShippingPromoCalculator = NewArrivalsFreeShippingPromoCalculator(
            clock = clock,
            stringTranslator = stringTranslator,
            dataLoader = dataLoader,
        )

        fetcher = BrandPageFaireFundedPromosFetcher(
            clock = clock,
            faireDirectDiscountBannerStringBuilder = faireDirectDiscountBannerStringBuilder,
            brandPromoCollectionFetcher = brandPromoCollectionFetcher,
            openingOrderDiscountChecker = openingOrderDiscountChecker,
            newArrivalsFreeShippingPromoCalculator = newArrivalsFreeShippingPromoCalculator,
            newArrivalsBrandFetcher = newArrivalsBrandFetcher,
            insiderExclusiveBrandFetcher = insiderExclusiveBrandFetcher,
            dataLoader = dataLoader,
            actionScopedRequestInformation = actionScopedRequestInformation,
        )
    }

    @Test
    fun `returns empty list when retailer is null`() {
        val promos = fetcher.getFaireFundedPromos(brand = brand, retailer = null, isFDRetailerWithFOI = false)

        assertThat(promos).isEmpty()
    }

    @Test
    fun `returns FAIRE_DIRECT_SIGN_UP_INCENTIVE when there is an unclaimed elevate discount and the retailer is not FOI`() {
        dataLoader.elevateDiscountCandidates = listOf(elevateCandidate())
        every {
            faireDirectDiscountBannerStringBuilder.buildPercentageBannerBrandPage(any(), any(), any(), any(), any(), any())
        } returns FaireDirectDiscountFormattedStrings(
            brandToken = brandToken,
            title = "title",
            description = "description",
            formattedDiscountBps = "5%",
            formattedDiscountAmount = null,
            formattedMaxPercentageDiscountAmount = "$10",
            formattedEndDate = "in 30 days",
        )

        val promos = fetcher.getFaireFundedPromos(brand = brand, retailer = retailer, isFDRetailerWithFOI = false)

        assertThat(promos.map { it.promoType }).containsExactly(FAIRE_DIRECT_SIGN_UP_INCENTIVE)
    }

    @Test
    fun `returns FAIRE_DIRECT_SIGN_UP_INCENTIVE_WITH_FOI when there is an unclaimed elevate discount and the retailer is FOI`() {
        dataLoader.elevateDiscountCandidates = listOf(elevateCandidate())
        every {
            faireDirectDiscountBannerStringBuilder.buildPercentageWithFoiBannerBrandPage(
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
            )
        } returns FaireDirectDiscountFormattedStrings(
            brandToken = brandToken,
            title = "title",
            description = "description",
            formattedDiscountBps = "5%",
            formattedDiscountAmount = null,
            formattedMaxPercentageDiscountAmount = "$10",
            formattedEndDate = "in 30 days",
        )

        val promos = fetcher.getFaireFundedPromos(brand = brand, retailer = retailer, isFDRetailerWithFOI = true)

        assertThat(promos.map { it.promoType }).containsExactly(FAIRE_DIRECT_SIGN_UP_INCENTIVE_WITH_FOI)
    }

    @Test
    fun `returns no sign-up promo when the only elevate discount is already claimed`() {
        dataLoader.elevateDiscountCandidates = listOf(elevateCandidate(claimedAt = clock.currentDateTime().minusDays(1)))

        val promos = fetcher.getFaireFundedPromos(brand = brand, retailer = retailer, isFDRetailerWithFOI = false)

        assertThat(promos).isEmpty()
    }

    @Test
    fun `returns no sign-up promo when the only elevate discount has expired`() {
        dataLoader.elevateDiscountCandidates = listOf(elevateCandidate(expiresAt = clock.currentDateTime().minusMinutes(1)))

        val promos = fetcher.getFaireFundedPromos(brand = brand, retailer = retailer, isFDRetailerWithFOI = true)

        assertThat(promos).isEmpty()
    }

    @Test
    fun `returns no sign-up promo when the only elevate discount expires exactly now`() {
        dataLoader.elevateDiscountCandidates = listOf(elevateCandidate(expiresAt = clock.currentDateTime()))

        val promos = fetcher.getFaireFundedPromos(brand = brand, retailer = retailer, isFDRetailerWithFOI = false)

        assertThat(promos).isEmpty()
    }

    @Test
    fun `builds the sign-up promo from the unclaimed unexpired candidate with the latest expiry`() {
        val now = clock.currentDateTime()
        dataLoader.elevateDiscountCandidates = listOf(
            elevateCandidate(amountBps = 100L, expiresAt = now.plusDays(10)),
            elevateCandidate(amountBps = 300L, expiresAt = now.plusDays(40)),
            elevateCandidate(amountBps = 900L, expiresAt = now.plusDays(90), claimedAt = now.minusDays(1)),
            elevateCandidate(amountBps = 700L, expiresAt = now.minusDays(1)),
        )
        every {
            faireDirectDiscountBannerStringBuilder.buildPercentageBannerBrandPage(any(), any(), any(), any(), any(), any())
        } returns FaireDirectDiscountFormattedStrings(
            brandToken = brandToken,
            title = "title",
            description = "description",
            formattedDiscountBps = "3%",
            formattedDiscountAmount = null,
            formattedMaxPercentageDiscountAmount = "$10",
            formattedEndDate = "in 40 days",
        )

        val promos = fetcher.getFaireFundedPromos(brand = brand, retailer = retailer, isFDRetailerWithFOI = false)

        assertThat(promos.map { it.promoType }).containsExactly(FAIRE_DIRECT_SIGN_UP_INCENTIVE)
        assertThat(promos.single().percentBps).isEqualTo(300L)
        assertThat(promos.single().endDate).isEqualTo(now.plusDays(40).millis)
    }

    @Test
    fun `returns OPENING_ORDER_DISCOUNT when the retailer is eligible for the opening order discount`() {
        every {
            openingOrderDiscountChecker.getEligibleDiscountData(any(), any())
        } returns EligibleDiscountData(
            expiresAt = clock.currentDateTime().plusDays(14).millis,
            discountBps = 1000L,
            recurring = false,
        )

        val promos = fetcher.getFaireFundedPromos(brand = brand, retailer = retailer, isFDRetailerWithFOI = false)

        assertThat(promos.map { it.promoType }).containsExactly(OPENING_ORDER_DISCOUNT)
    }

    @Test
    fun `returns NEW_ARRIVALS_FREE_SHIPPING when the brand is a new arrival in the retailer's continent`() {
        every { newArrivalsBrandFetcher.getNewArrivalBrands() } returns setOf(brandToken)
        dataLoader.newArrivalsFreeShippingBrandData = BrandPageNewArrivalsFreeShippingBrandData(
            shipsFromCountry = Country.USA,
            featuredNewArrivalsStartAt = clock.currentDateTime(),
            fdAdoptionIncentiveCompletedAt = null,
        )
        dataLoader.fyvClassification = BrandFirstYearValueClassification.STANDARD

        val promos = fetcher.getFaireFundedPromos(brand = brand, retailer = retailer, isFDRetailerWithFOI = false)

        assertThat(promos.map { it.promoType }).containsExactly(NEW_ARRIVALS_FREE_SHIPPING)
    }

    @Test
    fun `does not load the first year value classification when the brand is not a new arrival`() {
        every { newArrivalsBrandFetcher.getNewArrivalBrands() } returns setOf()

        fetcher.getFaireFundedPromos(brand = brand, retailer = retailer, isFDRetailerWithFOI = false)

        assertThat(dataLoader.fyvClassificationLoads).isEqualTo(0)
    }

    @Test
    fun `returns OPEN_CART_FOLLOWUP_INCENTIVE when there is an eligible open cart offer`() {
        dataLoader.openCartOffer = BrandPageOffer(
            discountBps = 750L,
            expireAt = clock.currentDateTime().plusDays(7),
            recurring = true,
        )

        val promos = fetcher.getFaireFundedPromos(brand = brand, retailer = retailer, isFDRetailerWithFOI = false)

        assertThat(promos.map { it.promoType }).containsExactly(OPEN_CART_FOLLOWUP_INCENTIVE)
    }

    @Test
    fun `uses the retailer's best time zone when it has one`() {
        val denver = DateTimeZone.forID("America/Denver")
        dataLoader.retailerBestTimeZone = denver
        dataLoader.openCartOffer = openCartOffer()

        val promos = fetcher.getFaireFundedPromos(brand = brand, retailer = retailer, isFDRetailerWithFOI = false)

        assertThat(promos.single().retailerTimeZone).isEqualTo(denver)
    }

    @Test
    fun `falls back to the request time zone when the retailer has no best time zone`() {
        dataLoader.retailerBestTimeZone = null
        dataLoader.openCartOffer = openCartOffer()
        every { actionScopedRequestInformation.getIfInScope() } returns mockk {
            every { timeZone } returns TimeZone.getTimeZone("America/Chicago")
        }

        val promos = fetcher.getFaireFundedPromos(brand = brand, retailer = retailer, isFDRetailerWithFOI = false)

        assertThat(promos.single().retailerTimeZone).isEqualTo(DateTimeZone.forID("America/Chicago"))
    }

    @Test
    fun `loads the faire-funded promo data once for all promos`() {
        dataLoader.elevateDiscountCandidates = listOf(elevateCandidate())
        dataLoader.openCartOffer = openCartOffer()
        every {
            faireDirectDiscountBannerStringBuilder.buildPercentageBannerBrandPage(any(), any(), any(), any(), any(), any())
        } returns FaireDirectDiscountFormattedStrings(
            brandToken = brandToken,
            title = "title",
            description = "description",
            formattedDiscountBps = "5%",
            formattedDiscountAmount = null,
            formattedMaxPercentageDiscountAmount = "$10",
            formattedEndDate = "in 30 days",
        )

        val promos = fetcher.getFaireFundedPromos(brand = brand, retailer = retailer, isFDRetailerWithFOI = false)

        assertThat(promos.map { it.promoType })
            .containsExactly(FAIRE_DIRECT_SIGN_UP_INCENTIVE, OPEN_CART_FOLLOWUP_INCENTIVE)
        assertThat(dataLoader.promoDataLoads).isEqualTo(1)
    }

    private fun openCartOffer(): BrandPageOffer = BrandPageOffer(
        discountBps = 750L,
        expireAt = clock.currentDateTime().plusDays(7),
        recurring = true,
    )

    private fun elevateCandidate(
        amountBps: Long = 500L,
        expiresAt: DateTime? = clock.currentDateTime().plusDays(30),
        claimedAt: DateTime? = null,
    ): BrandPageElevateDiscountCandidate = BrandPageElevateDiscountCandidate(
        claimedAt = claimedAt,
        expiresAt = expiresAt,
        amountBps = amountBps,
        maxAmount = FaireMoney(amountCents = 1000L, currency = "USD"),
        bonusAmount = FaireMoney(amountCents = 0L, currency = "USD"),
    )
}

private class FakeBrandPageFaireFundedPromoDataLoader(
    var elevateDiscountCandidates: List<BrandPageElevateDiscountCandidate> = listOf(),
    var openCartOffer: BrandPageOffer? = null,
    var retailerBestTimeZone: DateTimeZone? = DateTimeZone.UTC,
    var fyvClassification: BrandFirstYearValueClassification? = null,
    var newArrivalsFreeShippingBrandData: BrandPageNewArrivalsFreeShippingBrandData = BrandPageNewArrivalsFreeShippingBrandData(
        shipsFromCountry = Country.USA,
        featuredNewArrivalsStartAt = null,
        fdAdoptionIncentiveCompletedAt = null,
    ),
) : BrandPageFaireFundedPromoDataLoader {
    var promoDataLoads: Int = 0
    var fyvClassificationLoads: Int = 0

    override fun loadFaireFundedPromoData(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        now: DateTime,
    ): BrandPageFaireFundedPromoData {
        promoDataLoads++
        return BrandPageFaireFundedPromoData(
            retailerBestTimeZone = retailerBestTimeZone,
            newArrivalsFreeShippingBrandData = newArrivalsFreeShippingBrandData,
            elevateSignupDiscountCandidates = elevateDiscountCandidates,
            openCartFollowupOffer = openCartOffer,
        )
    }

    override fun getBrandFirstYearValueClassification(brandToken: Token<BRAND>): BrandFirstYearValueClassification? {
        fyvClassificationLoads++
        return fyvClassification
    }
}
