package com.faire.layout.replication

import com.faire.brand.reviews.BrandReviewEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.BRAND_REVIEW
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.BrandReviewQueries
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BrandReviewEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `consuming events creates a brand review`() {
        val token = Token.generate<BRAND_REVIEW>()
        val brandOrderToken = Token.generate<BRAND_ORDER>()

        eventBus.simulatePublish(
            BrandReviewEvent(
                token = token,
                version = 1L,
                brandToken = Token.generate<BRAND>(),
                retailerToken = Token.generate<RETAILER>(),
                brandOrderToken = brandOrderToken,
                rating = 5,
                deleted = false,
                removedAt = null,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val review = BrandReviewQueries.singleOrNullByBrandOrderToken(session, brandOrderToken)
            assertThat(review).isNotNull()
            assertThat(review!!.token).isEqualTo(token)
            assertThat(review.brandOrderToken).isEqualTo(brandOrderToken)
            assertThat(review.deleted).isFalse()
        }
    }

    @Test
    fun `consuming update event marks review as deleted`() {
        val token = Token.generate<BRAND_REVIEW>()
        val brandOrderToken = Token.generate<BRAND_ORDER>()

        eventBus.simulatePublish(
            BrandReviewEvent(
                token = token,
                version = 1L,
                brandToken = Token.generate<BRAND>(),
                retailerToken = Token.generate<RETAILER>(),
                brandOrderToken = brandOrderToken,
                rating = 3,
                deleted = false,
                removedAt = null,
            ),
        )

        eventBus.simulatePublish(
            BrandReviewEvent(
                token = token,
                version = 2L,
                brandToken = Token.generate<BRAND>(),
                retailerToken = Token.generate<RETAILER>(),
                brandOrderToken = brandOrderToken,
                rating = 3,
                deleted = true,
                removedAt = null,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val review = BrandReviewQueries.singleOrNullByBrandOrderToken(session, brandOrderToken)
            assertThat(review).isNull()
        }
    }

    @Test
    fun `consuming event with null brandOrderToken works`() {
        val token = Token.generate<BRAND_REVIEW>()

        eventBus.simulatePublish(
            BrandReviewEvent(
                token = token,
                version = 1L,
                brandToken = Token.generate<BRAND>(),
                retailerToken = Token.generate<RETAILER>(),
                brandOrderToken = null,
                rating = 4,
                deleted = false,
                removedAt = null,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val review = BrandReviewQueries.singleOrNullByBrandOrderToken(session, Token.generate())
            assertThat(review).isNull()
        }
    }
}
