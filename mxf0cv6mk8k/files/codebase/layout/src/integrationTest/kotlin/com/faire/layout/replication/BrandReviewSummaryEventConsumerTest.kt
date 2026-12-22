package com.faire.layout.replication

import com.faire.brand.reviews.BrandReviewSummaryEvent
import com.faire.brand.reviews.BrandReviewSummaryFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.BrandReviewSummariesQueries
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BrandReviewSummaryEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandReviewSummaryFetcher: BrandReviewSummaryFetcher

    @Test
    fun `consuming events works correctly`() {
        val brandToken = Token.generate<BRAND>()
        val initialCounts = mapOf(1L to 1L, 3L to 2L, 5L to 2L)
        eventBus.simulatePublish(
            BrandReviewSummaryEvent(
                brandToken = brandToken,
                overallRating = 3.5f,
                totalReviews = 5,
                version = 0,
                reviewCountByRating = initialCounts,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            with(BrandReviewSummariesQueries.getBrandReviewSummary(session, brandToken)) {
                assertThat(this!!.brandToken).isEqualTo(brandToken)
                assertThat(rating).isEqualTo(3.5f)
                assertThat(reviewCount).isEqualTo(5)
                assertThat(reviewCountByRating).isEqualTo(initialCounts)
            }
        }

        val updatedCounts = mapOf(1L to 1L, 2L to 0L, 3L to 2L, 4L to 1L, 5L to 3L)
        eventBus.simulatePublish(
            BrandReviewSummaryEvent(
                brandToken = brandToken,
                overallRating = 4f,
                totalReviews = 7,
                version = 1,
                reviewCountByRating = updatedCounts,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            with(BrandReviewSummariesQueries.getBrandReviewSummary(session, brandToken)) {
                assertThat(this!!.brandToken).isEqualTo(brandToken)
                assertThat(rating).isEqualTo(4f)
                assertThat(reviewCount).isEqualTo(7)
                assertThat(reviewCountByRating).isEqualTo(updatedCounts)
            }
        }
    }

    @Test
    fun `consuming legacy null reviewCountByRating and same-version backfill event works correctly`() {
        val brandToken = Token.generate<BRAND>()
        eventBus.simulatePublish(
            BrandReviewSummaryEvent(
                brandToken = brandToken,
                overallRating = 4.2f,
                totalReviews = 5,
                version = 3,
                reviewCountByRating = null,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            with(BrandReviewSummariesQueries.getBrandReviewSummary(session, brandToken)!!) {
                assertThat(rating).isEqualTo(4.2f)
                assertThat(reviewCount).isEqualTo(5)
                assertThat(reviewCountByRating).isNull()
                assertThat(sourceVersion).isEqualTo(3)
            }
        }
        assertThat(brandReviewSummaryFetcher.getBrandReviewSummary(brandToken)!!.reviewCountByRating).isEmpty()

        val backfilledCounts = mapOf(4L to 1L, 5L to 4L)
        eventBus.simulatePublish(
            BrandReviewSummaryEvent(
                brandToken = brandToken,
                overallRating = 4.2f,
                totalReviews = 5,
                version = 3,
                reviewCountByRating = backfilledCounts,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            with(BrandReviewSummariesQueries.getBrandReviewSummary(session, brandToken)!!) {
                assertThat(rating).isEqualTo(4.2f)
                assertThat(reviewCount).isEqualTo(5)
                assertThat(reviewCountByRating).isEqualTo(backfilledCounts)
                assertThat(sourceVersion).isEqualTo(3)
            }
        }
        assertThat(brandReviewSummaryFetcher.getBrandReviewSummary(brandToken)!!.reviewCountByRating)
            .isEqualTo(backfilledCounts)
    }

    @Test
    fun `consuming higher-version legacy null event overwrites stored reviewCountByRating to null`() {
        val brandToken = Token.generate<BRAND>()
        eventBus.simulatePublish(
            BrandReviewSummaryEvent(
                brandToken = brandToken,
                overallRating = 4.6f,
                totalReviews = 5,
                version = 1,
                reviewCountByRating = mapOf(4L to 2L, 5L to 3L),
            ),
        )

        eventBus.simulatePublish(
            BrandReviewSummaryEvent(
                brandToken = brandToken,
                overallRating = 4.5f,
                totalReviews = 6,
                version = 2,
                reviewCountByRating = null,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            with(BrandReviewSummariesQueries.getBrandReviewSummary(session, brandToken)!!) {
                assertThat(rating).isEqualTo(4.5f)
                assertThat(reviewCount).isEqualTo(6)
                assertThat(reviewCountByRating).isNull()
                assertThat(sourceVersion).isEqualTo(2)
            }
        }
        assertThat(brandReviewSummaryFetcher.getBrandReviewSummary(brandToken)!!.reviewCountByRating).isEmpty()
    }

    @Test
    fun `consuming empty reviewCountByRating map persists non-null empty map distinct from null`() {
        val brandToken = Token.generate<BRAND>()
        eventBus.simulatePublish(
            BrandReviewSummaryEvent(
                brandToken = brandToken,
                overallRating = 0f,
                totalReviews = 0,
                version = 0,
                reviewCountByRating = mapOf(),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            with(BrandReviewSummariesQueries.getBrandReviewSummary(session, brandToken)!!) {
                assertThat(reviewCountByRating).isNotNull()
                assertThat(reviewCountByRating).isEmpty()
            }
        }
        assertThat(brandReviewSummaryFetcher.getBrandReviewSummary(brandToken)!!.reviewCountByRating).isEmpty()
    }

    @Test
    fun `BrandReviewSummaryFetcher works correctly`() {
        val brandToken = Token.generate<BRAND>()
        val initialCounts = mapOf(1L to 1L, 2L to 1L, 4L to 1L, 5L to 2L)
        eventBus.simulatePublish(
            BrandReviewSummaryEvent(
                brandToken = brandToken,
                overallRating = 3.5f,
                totalReviews = 5,
                version = 0,
                reviewCountByRating = initialCounts,
            ),
        )

        with(brandReviewSummaryFetcher.getBrandReviewSummary(brandToken)) {
            assertThat(this!!.rating).isEqualTo(3.5f)
            assertThat(reviewCount).isEqualTo(5)
            assertThat(reviewCountByRating).isEqualTo(initialCounts)
        }

        with(brandReviewSummaryFetcher.getBrandReviewSummaries(setOf(brandToken))[brandToken]) {
            assertThat(this!!.rating).isEqualTo(3.5f)
            assertThat(reviewCount).isEqualTo(5)
            assertThat(reviewCountByRating).isEqualTo(initialCounts)
        }

        val updatedCounts = mapOf(1L to 1L, 2L to 1L, 4L to 1L, 5L to 3L)
        eventBus.simulatePublish(
            BrandReviewSummaryEvent(
                brandToken = brandToken,
                overallRating = 4f,
                totalReviews = 6,
                version = 1,
                reviewCountByRating = updatedCounts,
            ),
        )

        with(brandReviewSummaryFetcher.getBrandReviewSummary(brandToken)) {
            assertThat(this!!.rating).isEqualTo(4f)
            assertThat(reviewCount).isEqualTo(6)
            assertThat(reviewCountByRating).isEqualTo(updatedCounts)
        }

        with(brandReviewSummaryFetcher.getBrandReviewSummaries(setOf(brandToken))[brandToken]) {
            assertThat(this!!.rating).isEqualTo(4f)
            assertThat(reviewCount).isEqualTo(6)
            assertThat(reviewCountByRating).isEqualTo(updatedCounts)
        }
    }
}
