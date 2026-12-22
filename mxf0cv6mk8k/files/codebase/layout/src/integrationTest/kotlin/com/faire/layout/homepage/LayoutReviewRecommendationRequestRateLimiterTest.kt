package com.faire.layout.homepage

import com.faire.brand.reviews.recommendations.ReviewRecommendationRequestType
import com.faire.brand.reviews.recommendations.ReviewRecommendationRequestType.MOBILE_HOMEPAGE_BANNER
import com.faire.brand.reviews.recommendations.ReviewRecommendationRequestType.PUSH_NOTIFICATION
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.proto.data.BrandOrder
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class LayoutReviewRecommendationRequestRateLimiterTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var rateLimiter: LayoutReviewRecommendationRequestRateLimiter

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    private lateinit var retailerToken: Token<RETAILER>
    private lateinit var brandToken: Token<BRAND>
    private lateinit var brandOrderToken: Token<BRAND_ORDER>

    @BeforeEach
    fun setUp() {
        retailerToken = Token.generate()
        brandToken = Token.generate()
        val brandOrderEvent = testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = BrandOrder.State.DELIVERED,
            deliveredAt = clock.currentDateTime(),
        )
        brandOrderToken = brandOrderEvent.token
    }

    @Test
    fun `recordRequest persists request and is readable via getLatestBrandOrderRequestSentToRetailer`() {
        val sentAt = clock.currentDateTime()

        rateLimiter.recordRequest(
            retailerToken = retailerToken,
            brandOrderToken = brandOrderToken,
            type = MOBILE_HOMEPAGE_BANNER,
            sentAt = sentAt,
        )

        val result = rateLimiter.getLatestBrandOrderRequestSentToRetailer(retailerToken, MOBILE_HOMEPAGE_BANNER)
        assertThat(result).isNotNull()
        assertThat(result!!.brandOrderToken).isEqualTo(brandOrderToken)
        assertThat(result.brandToken).isEqualTo(brandToken)
    }

    @Test
    fun `hasRequestBeenSentForBrandOrder returns false when no request exists`() {
        assertThat(
            rateLimiter.hasRequestBeenSentForBrandOrder(brandOrderToken, PUSH_NOTIFICATION),
        ).isFalse()
    }

    @Test
    fun `hasRequestBeenSentForBrandOrder returns true when request exists for type`() {
        seedRequest(type = PUSH_NOTIFICATION)

        assertThat(
            rateLimiter.hasRequestBeenSentForBrandOrder(brandOrderToken, PUSH_NOTIFICATION),
        ).isTrue()
    }

    @Test
    fun `hasRequestBeenSentForBrandOrder returns false for different type`() {
        seedRequest(type = PUSH_NOTIFICATION)

        assertThat(
            rateLimiter.hasRequestBeenSentForBrandOrder(brandOrderToken, MOBILE_HOMEPAGE_BANNER),
        ).isFalse()
    }

    @Test
    fun `getLatestBrandOrderRequestSentToRetailer returns null when no request exists`() {
        assertThat(
            rateLimiter.getLatestBrandOrderRequestSentToRetailer(retailerToken, PUSH_NOTIFICATION),
        ).isNull()
    }

    @Test
    fun `getLatestBrandOrderRequestSentToRetailer returns latest brand order info`() {
        seedRequest(type = PUSH_NOTIFICATION)

        val result = rateLimiter.getLatestBrandOrderRequestSentToRetailer(retailerToken, PUSH_NOTIFICATION)

        assertThat(result).isNotNull()
        assertThat(result!!.brandOrderToken).isEqualTo(brandOrderToken)
        assertThat(result.brandToken).isEqualTo(brandToken)
    }

    @Test
    fun `getLatestBrandOrderRequestSentToRetailer returns null for different type`() {
        seedRequest(type = PUSH_NOTIFICATION)

        assertThat(
            rateLimiter.getLatestBrandOrderRequestSentToRetailer(retailerToken, MOBILE_HOMEPAGE_BANNER),
        ).isNull()
    }

    private fun seedRequest(type: ReviewRecommendationRequestType) {
        rateLimiter.recordRequest(
            retailerToken = retailerToken,
            brandOrderToken = brandOrderToken,
            type = type,
            sentAt = clock.currentDateTime(),
        )
    }
}
