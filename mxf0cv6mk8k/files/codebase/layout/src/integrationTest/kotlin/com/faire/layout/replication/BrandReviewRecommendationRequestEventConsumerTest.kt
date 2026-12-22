package com.faire.layout.replication

import com.faire.brand.reviews.BrandReviewRecommendationRequestEvent
import com.faire.brand.reviews.recommendations.ReviewRecommendationRequestType
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.BrandReviewRecommendationRequestQueries
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BrandReviewRecommendationRequestEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `consuming event creates a recommendation request`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandOrderToken = Token.generate<BRAND_ORDER>()

        eventBus.simulatePublish(
            BrandReviewRecommendationRequestEvent(
                token = Token.generate(),
                version = 1L,
                retailerToken = retailerToken,
                brandOrderToken = brandOrderToken,
                type = ReviewRecommendationRequestType.MOBILE_HOMEPAGE_BANNER.name,
                sentAt = clock.currentDateTime(),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val requestedTokens = BrandReviewRecommendationRequestQueries.getRequestedBrandOrderTokens(
                session = session,
                brandOrderTokens = setOf(brandOrderToken),
            )
            assertThat(requestedTokens).containsExactly(brandOrderToken)
        }
    }

    @Test
    fun `getRequestedBrandOrderTokens returns empty for unknown tokens`() {
        transactor.callPrimaryReadOnly { session ->
            val requestedTokens = BrandReviewRecommendationRequestQueries.getRequestedBrandOrderTokens(
                session = session,
                brandOrderTokens = setOf(Token.generate()),
            )
            assertThat(requestedTokens).isEmpty()
        }
    }
}
