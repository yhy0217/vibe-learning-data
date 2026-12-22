package com.faire.layout.homepage

import com.faire.brand.reviews.BrandReviewSuggester
import com.faire.brand.reviews.BrandReviewSuggester.BrandOrderInfo
import com.faire.brand.reviews.CoreBrandReviewSettings.BRAND_REVIEW_MOBILE_BANNER_ORDER_LOOK_BACK_RANGE_IN_DAYS
import com.faire.brand.reviews.CoreBrandReviewSettings.BRAND_REVIEW_MOBILE_BANNER_RECOMMENDATION_COOLDOWN_IN_SECONDS
import com.faire.brand.reviews.recommendations.ReviewRecommendationRequestRateLimiter
import com.faire.brand.reviews.recommendations.ReviewRecommendationRequestType.MOBILE_HOMEPAGE_BANNER
import com.faire.brand.reviews.reviewForBrandOrder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.UrlFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.WriteModeAdjudicator
import com.faire.core.time.Clock
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.BrandReviewMobileBannerLookBackWindowInDays
import com.faire.proto.data.UserMilestone
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class BrandReviewMobileHomepageBannerRecommendationServiceTest {
    private val brandReviewSuggester = mockk<BrandReviewSuggester>()
    private val settings = mockk<Settings>()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>()
    private val urlFactoryBuilder = mockk<UrlFactory.Builder>()
    private val urlFactory = mockk<UrlFactory>()
    private val clock = mockk<Clock>()
    private val rateLimiter = mockk<ReviewRecommendationRequestRateLimiter>(relaxed = true)
    private val userMilestonesService = mockk<LeanUserMilestonesService>(relaxed = true)
    private val dataFetcher = mockk<BrandReviewBannerDataFetcher>()
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val sessionData = mockk<SessionData>()
    private val writeModeAdjudicator = mockk<WriteModeAdjudicator>()

    private val service = BrandReviewMobileHomepageBannerRecommendationService(
        brandReviewSuggester = brandReviewSuggester,
        settings = settings,
        urlFactoryBuilder = urlFactoryBuilderProvider,
        clock = clock,
        rateLimiter = rateLimiter,
        userMilestonesService = userMilestonesService,
        dataFetcher = dataFetcher,
        sessionDataProvider = sessionDataProvider,
        writeModeAdjudicator = writeModeAdjudicator,
    )

    @BeforeEach
    fun setUp() {
        mockkStatic("com.faire.brand.reviews.BrandReviewsUrlFactoryExtensionsKt")
        every { sessionDataProvider.get() } returns sessionData
        every { sessionData.isImpersonating } returns false
        every { writeModeAdjudicator.isReadOnly() } returns false
    }

    @AfterEach
    fun tearDown() {
        unmockkStatic("com.faire.brand.reviews.BrandReviewsUrlFactoryExtensionsKt")
    }

    private val retailerToken = Token.generate<RETAILER>()
    private val brandOrderToken = Token.generate<BRAND_ORDER>()
    private val brandToken = Token.generate<BRAND>()
    private val now = DateTime(2026, 1, 1, 12, 0)
    private val deliveredAt = now.minusDays(5)

    @Test
    fun `resolveRecommendation returns null when no current recommendation and no suggestion available`() {
        every { rateLimiter.getLatestBrandOrderRequestSentToRetailer(retailerToken, MOBILE_HOMEPAGE_BANNER) } returns null
        every { brandReviewSuggester.getSuggestedBrandOrderForMobileBanner(retailerToken) } returns null

        assertThat(service.resolveRecommendation(retailerToken)).isNull()
    }

    @Test
    fun `resolveRecommendation returns recommendation when no current recommendation and suggester provides order`() {
        every { rateLimiter.getLatestBrandOrderRequestSentToRetailer(retailerToken, MOBILE_HOMEPAGE_BANNER) } returns null
        every { brandReviewSuggester.getSuggestedBrandOrderForMobileBanner(retailerToken) } returns sampleBrandOrderInfo()
        setupUrlFactory()
        every { dataFetcher.getBrandOrderDetails(brandOrderToken) } returns sampleBrandOrderDetails()

        val result = service.resolveRecommendation(retailerToken)

        assertThat(result).isNotNull()
        assertThat(result!!.brandOrderToken).isEqualTo(brandOrderToken)
        assertThat(result.brandName).isEqualTo("Test Brand")
    }

    @Test
    fun `resolveRecommendation generates new recommendation after max views and cooldown elapsed`() {
        val newOrderToken = Token.generate<BRAND_ORDER>()
        every { rateLimiter.getLatestBrandOrderRequestSentToRetailer(retailerToken, MOBILE_HOMEPAGE_BANNER) } returns sampleBrandOrderInfo()
        every { clock.currentDateTime() } returns now
        every { settings.get(BRAND_REVIEW_MOBILE_BANNER_RECOMMENDATION_COOLDOWN_IN_SECONDS) } returns 604800L
        every { userMilestonesService.getRetailerMilestoneWithMaxCount(retailerToken, any()) } returns
            UserMilestone(count = 3L, updatedAt = now.minusDays(10).millis)
        every { brandReviewSuggester.getSuggestedBrandOrderForMobileBanner(retailerToken) } returns sampleBrandOrderInfo(newOrderToken)
        setupUrlFactory()
        every { dataFetcher.getBrandOrderDetails(newOrderToken) } returns sampleBrandOrderDetails()

        val result = service.resolveRecommendation(retailerToken)

        assertThat(result!!.brandOrderToken).isEqualTo(newOrderToken)
    }

    @Test
    fun `resolveRecommendation returns null when current recommendation is invalid and retailer is in cooldown`() {
        every { rateLimiter.getLatestBrandOrderRequestSentToRetailer(retailerToken, MOBILE_HOMEPAGE_BANNER) } returns sampleBrandOrderInfo()
        every { clock.currentDateTime() } returns now
        every { settings.get(BRAND_REVIEW_MOBILE_BANNER_RECOMMENDATION_COOLDOWN_IN_SECONDS) } returns 604800L
        every { userMilestonesService.getRetailerMilestoneWithMaxCount(retailerToken, any()) } returns
            UserMilestone(count = 3L, updatedAt = now.minusDays(1).millis)
        every { dataFetcher.isOrderAlreadyReviewed(brandOrderToken) } returns true

        assertThat(service.resolveRecommendation(retailerToken)).isNull()
    }

    @Test
    fun `validateAndPrepareForRequest returns null when order is already reviewed`() {
        every { dataFetcher.isOrderAlreadyReviewed(brandOrderToken) } returns true

        assertThat(service.validateAndPrepareForRequest(mockContext(), sampleRecommendation())).isNull()
    }

    @Test
    fun `validateAndPrepareForRequest returns null when order is stale`() {
        val staleRecommendation = sampleRecommendation(deliveredAt = now.minusDays(35))
        every { dataFetcher.isOrderAlreadyReviewed(brandOrderToken) } returns false
        every { clock.currentDateTime() } returns now
        every { settings.get(BRAND_REVIEW_MOBILE_BANNER_ORDER_LOOK_BACK_RANGE_IN_DAYS) } returns
            BrandReviewMobileBannerLookBackWindowInDays(start = 30L)

        assertThat(service.validateAndPrepareForRequest(mockContext(), staleRecommendation)).isNull()
    }

    @Test
    fun `validateAndPrepareForRequest returns null when retailer is in fatigue cooldown`() {
        every { dataFetcher.isOrderAlreadyReviewed(brandOrderToken) } returns false
        every { clock.currentDateTime() } returns now
        every { settings.get(BRAND_REVIEW_MOBILE_BANNER_ORDER_LOOK_BACK_RANGE_IN_DAYS) } returns
            BrandReviewMobileBannerLookBackWindowInDays(start = 30L)
        every { settings.get(BRAND_REVIEW_MOBILE_BANNER_RECOMMENDATION_COOLDOWN_IN_SECONDS) } returns 604800L
        every { userMilestonesService.getRetailerMilestoneWithMaxCount(retailerToken, any()) } returns
            UserMilestone(count = 3L, updatedAt = now.minusDays(1).millis)

        assertThat(service.validateAndPrepareForRequest(mockContext(), sampleRecommendation())).isNull()
    }

    @Test
    fun `validateAndPrepareForRequest returns null when same banner has exceeded max view count`() {
        every { dataFetcher.isOrderAlreadyReviewed(brandOrderToken) } returns false
        every { clock.currentDateTime() } returns now
        every { settings.get(BRAND_REVIEW_MOBILE_BANNER_ORDER_LOOK_BACK_RANGE_IN_DAYS) } returns
            BrandReviewMobileBannerLookBackWindowInDays(start = 30L)
        every { settings.get(BRAND_REVIEW_MOBILE_BANNER_RECOMMENDATION_COOLDOWN_IN_SECONDS) } returns 604800L
        every { userMilestonesService.getRetailerMilestoneWithMaxCount(retailerToken, any()) } returns
            UserMilestone(count = 3L, updatedAt = now.minusDays(10).millis)
        every { rateLimiter.getLatestBrandOrderRequestSentToRetailer(retailerToken, MOBILE_HOMEPAGE_BANNER) } returns
            sampleBrandOrderInfo()

        assertThat(service.validateAndPrepareForRequest(mockContext(), sampleRecommendation())).isNull()
    }

    @Test
    fun `validateAndPrepareForRequest resets view count and records request for a new banner`() {
        val userToken = Token.generate<USER>()
        every { dataFetcher.isOrderAlreadyReviewed(brandOrderToken) } returns false
        every { clock.currentDateTime() } returns now
        every { settings.get(BRAND_REVIEW_MOBILE_BANNER_ORDER_LOOK_BACK_RANGE_IN_DAYS) } returns
            BrandReviewMobileBannerLookBackWindowInDays(start = 30L)
        every { settings.get(BRAND_REVIEW_MOBILE_BANNER_RECOMMENDATION_COOLDOWN_IN_SECONDS) } returns 604800L
        every { userMilestonesService.getRetailerMilestoneWithMaxCount(retailerToken, any()) } returns null
        every { rateLimiter.getLatestBrandOrderRequestSentToRetailer(retailerToken, MOBILE_HOMEPAGE_BANNER) } returns null
        every { dataFetcher.getUserTokensBelongingToRetailer(retailerToken) } returns setOf(userToken)
        every { rateLimiter.hasRequestBeenSentForBrandOrder(brandOrderToken, MOBILE_HOMEPAGE_BANNER) } returns false

        val result = service.validateAndPrepareForRequest(mockContext(), sampleRecommendation())

        assertThat(result).isNotNull()
    }

    @Test
    fun `validateAndPrepareForRequest still returns recommendation when impersonating in read-only mode`() {
        every { sessionData.isImpersonating } returns true
        every { writeModeAdjudicator.isReadOnly() } returns true
        every { dataFetcher.isOrderAlreadyReviewed(brandOrderToken) } returns false
        every { clock.currentDateTime() } returns now
        every { settings.get(BRAND_REVIEW_MOBILE_BANNER_ORDER_LOOK_BACK_RANGE_IN_DAYS) } returns
            BrandReviewMobileBannerLookBackWindowInDays(start = 30L)
        every { settings.get(BRAND_REVIEW_MOBILE_BANNER_RECOMMENDATION_COOLDOWN_IN_SECONDS) } returns 604800L
        every { userMilestonesService.getRetailerMilestoneWithMaxCount(retailerToken, any()) } returns null
        every { rateLimiter.getLatestBrandOrderRequestSentToRetailer(retailerToken, MOBILE_HOMEPAGE_BANNER) } returns null
        every { dataFetcher.getUserTokensBelongingToRetailer(retailerToken) } throws
            IllegalStateException("Cannot save in a read-only transaction")
        every { rateLimiter.recordRequest(any(), any(), any(), any()) } throws
            IllegalStateException("Cannot save in a read-only transaction")

        val result = service.validateAndPrepareForRequest(mockContext(), sampleRecommendation())

        assertThat(result).isNotNull()
    }

    private fun sampleBrandOrderInfo(orderToken: Token<BRAND_ORDER> = brandOrderToken): BrandOrderInfo = BrandOrderInfo(
        brandOrderToken = orderToken,
        brandToken = brandToken,
        isVeryFirstOrderForBrand = false,
        deliveredAt = deliveredAt,
    )

    private fun sampleBrandOrderDetails(): BrandReviewBannerDataFetcher.BrandOrderDetails = BrandReviewBannerDataFetcher.BrandOrderDetails(
        brandName = "Test Brand",
        productImages = listOf(),
        deliveredAt = deliveredAt,
    )

    private fun sampleRecommendation(
        deliveredAt: DateTime = this.deliveredAt,
    ): BrandReviewMobileHomepageBannerRecommendation = BrandReviewMobileHomepageBannerRecommendation(
        brandOrderToken = brandOrderToken,
        deliveredAt = deliveredAt,
        brandName = "Test Brand",
        productImages = listOf(),
        ctaLink = "https://faire.com",
        onClickEventName = "brand_review_requests",
        loggingData = null,
        milestone = UserMilestone(),
    )

    private fun mockContext(): LayoutCompilerContext = mockk<LayoutCompilerContext> {
        every { retailerToken } returns this@BrandReviewMobileHomepageBannerRecommendationServiceTest.retailerToken
    }

    private fun setupUrlFactory() {
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = true) } returns urlFactory
        every { urlFactory.reviewForBrandOrder(any(), any()) } returns "https://faire.com/review".toHttpUrl()
    }
}
