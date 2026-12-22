package com.faire.layout.replication

import com.faire.brand.reviews.BrandReviewRecommendationEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.BrandReviewRecommendationQueries
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BrandReviewRecommendationEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `consuming event creates a recommendation`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandOrderToken = Token.generate<BRAND_ORDER>()

        eventBus.simulatePublish(
            BrandReviewRecommendationEvent(
                version = 1L,
                retailerToken = retailerToken,
                brandOrderToken = brandOrderToken,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val tokens = BrandReviewRecommendationQueries.getActiveBrandOrderTokensForRetailer(session, retailerToken)
            assertThat(tokens).containsExactly(brandOrderToken)
        }
    }

    @Test
    fun `consuming event with deletedAt excludes from active results`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandOrderToken = Token.generate<BRAND_ORDER>()

        eventBus.simulatePublish(
            BrandReviewRecommendationEvent(
                version = 1L,
                retailerToken = retailerToken,
                brandOrderToken = brandOrderToken,
            ),
        )

        eventBus.simulatePublish(
            BrandReviewRecommendationEvent(
                version = 1L,
                retailerToken = retailerToken,
                brandOrderToken = brandOrderToken,
                deletedAt = clock.currentDateTime(),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val tokens = BrandReviewRecommendationQueries.getActiveBrandOrderTokensForRetailer(session, retailerToken)
            assertThat(tokens).isEmpty()
        }
    }

    @Test
    fun `consuming update event updates the recommendation`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandOrderToken = Token.generate<BRAND_ORDER>()

        eventBus.simulatePublish(
            BrandReviewRecommendationEvent(
                version = 1L,
                retailerToken = retailerToken,
                brandOrderToken = brandOrderToken,
            ),
        )

        eventBus.simulatePublish(
            BrandReviewRecommendationEvent(
                version = 2L,
                retailerToken = retailerToken,
                brandOrderToken = brandOrderToken,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val tokens = BrandReviewRecommendationQueries.getActiveBrandOrderTokensForRetailer(session, retailerToken)
            assertThat(tokens).containsExactly(brandOrderToken)
        }
    }
}
