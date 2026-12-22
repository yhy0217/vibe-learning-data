package com.faire.layout.homepage

import com.faire.brand.reviews.recommendations.ReviewRecommendationRequestType.MOBILE_HOMEPAGE_BANNER
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.WriteModeAdjudicator
import com.faire.layout.LayoutServiceSetting.ENABLE_BRAND_REVIEW_BANNER_RECOMMENDER_WRITES_BY_RETAILER_260507
import com.faire.layout.persistence.DbLayoutBrandReviewBannerRecommendationRequest
import com.faire.persistence.FakeTransactor
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class LayoutReviewRecommendationRequestRateLimiterImpersonationTest {
    @Test
    fun `recordRequest does not persist when impersonating in read-only mode`() {
        val settings = mockk<Settings>()
        val retailerToken = Token.generate<RETAILER>()
        every {
            settings.get(retailerToken, ENABLE_BRAND_REVIEW_BANNER_RECOMMENDER_WRITES_BY_RETAILER_260507)
        } returns true

        val sessionData = mockk<SessionData>()
        every { sessionData.isImpersonating } returns true
        val sessionDataProvider = mockk<SessionDataProvider>()
        every { sessionDataProvider.get() } returns sessionData
        val writeModeAdjudicator = mockk<WriteModeAdjudicator>()
        every { writeModeAdjudicator.isReadOnly() } returns true

        val rateLimiter = LayoutReviewRecommendationRequestRateLimiter(
            transactor = FakeTransactor,
            settings = settings,
            factory = mockk<DbLayoutBrandReviewBannerRecommendationRequest.Factory>(),
            sessionDataProvider = sessionDataProvider,
            writeModeAdjudicator = writeModeAdjudicator,
        )

        rateLimiter.recordRequest(
            retailerToken = retailerToken,
            brandOrderToken = Token.generate<BRAND_ORDER>(),
            type = MOBILE_HOMEPAGE_BANNER,
            sentAt = DateTime(2026, 1, 1, 0, 0),
        )
    }
}
