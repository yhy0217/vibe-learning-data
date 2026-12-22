package com.faire.carts.retailer_engagement_signals

import com.faire.carts.retailer_engagement_signals.RetailerEngagementActionType.BRAND_SEARCH
import com.faire.carts.retailer_engagement_signals.RetailerEngagementActionType.BRAND_VIEW
import com.faire.carts.retailer_engagement_signals.RetailerEngagementActionType.PRODUCT_VIEW
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_MARKETING)
internal class RetailerEngagementSignalRankerTest {
    private val now = DateTime(2026, 11, 24, 12, 0, DateTimeZone.UTC)
    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val cartToken = Token.generate<CART>()

    @Test
    fun `is not due while the retailer's newest action is less than 7 hours old`() {
        assertThat(RetailerEngagementSignalRanker.isDue(now.minusMinutes(419), now)).isFalse()
    }

    @Test
    fun `is not due when the retailer's newest action is exactly 7 hours old`() {
        assertThat(RetailerEngagementSignalRanker.isDue(now.minusHours(7), now)).isFalse()
    }

    @Test
    fun `is due once the retailer's newest action is just over 7 hours old`() {
        assertThat(RetailerEngagementSignalRanker.isDue(now.minusHours(7).minusMillis(1), now)).isTrue()
    }

    @Test
    fun `is due when the retailer's newest action is exactly 8 hours old`() {
        assertThat(RetailerEngagementSignalRanker.isDue(now.minusHours(8), now)).isTrue()
    }

    @Test
    fun `is not due once the retailer's newest action is more than 8 hours old`() {
        assertThat(RetailerEngagementSignalRanker.isDue(now.minusHours(8).minusMillis(1), now)).isFalse()
    }

    @Test
    fun `ranks nothing when the retailer acted again within the last 7 hours`() {
        val candidates = listOf(
            candidate(PRODUCT_VIEW, "p_a", now.minusMinutes(450)),
            candidate(BRAND_VIEW, "b_a", now.minusMinutes(419)),
        )

        assertThat(RetailerEngagementSignalRanker.rank(candidates, now)).isEmpty()
    }

    @Test
    fun `ranks a retailer whose newest action is older than 8 hours, since its job may have waited in the queue`() {
        val productView = candidate(PRODUCT_VIEW, "p_a", now.minusMinutes(510))

        assertThat(RetailerEngagementSignalRanker.rank(listOf(productView), now)).containsExactly(productView)
    }

    @Test
    fun `ranks nothing when the retailer has no actions`() {
        assertThat(RetailerEngagementSignalRanker.rank(listOf(), now)).isEmpty()
    }

    @Test
    fun `ranks a product view ahead of a more recent brand view and brand search`() {
        val productView = candidate(PRODUCT_VIEW, "p_a", now.minusHours(12))
        val brandView = candidate(BRAND_VIEW, "b_a", now.minusHours(10))
        val brandSearch = candidate(BRAND_SEARCH, "b_b", now.minusMinutes(450))

        assertThat(RetailerEngagementSignalRanker.rank(listOf(brandSearch, brandView, productView), now))
            .containsExactly(productView, brandView, brandSearch)
    }

    @Test
    fun `drops actions more than 8 hours before the retailer's newest action`() {
        val newest = now.minusMinutes(450)
        val brandSearch = candidate(BRAND_SEARCH, "b_a", newest)
        val edgeProductView = candidate(PRODUCT_VIEW, "p_a", newest.minusHours(8))
        val staleProductView = candidate(PRODUCT_VIEW, "p_b", newest.minusHours(8).minusMillis(1))

        assertThat(RetailerEngagementSignalRanker.rank(listOf(staleProductView, edgeProductView, brandSearch), now))
            .containsExactly(edgeProductView, brandSearch)
    }

    @Test
    fun `ranks the most recent action of a type first, then the higher interaction count, then the entity token`() {
        val newest = now.minusMinutes(450)
        val olderView = candidate(PRODUCT_VIEW, "p_a", newest.minusHours(1), interactionCount = 10L)
        val newestView = candidate(PRODUCT_VIEW, "p_b", newest, interactionCount = 1L)
        val tiedLowerCount = candidate(PRODUCT_VIEW, "p_c", newest.minusMinutes(30), interactionCount = 2L)
        val tiedHigherCountLaterToken = candidate(PRODUCT_VIEW, "p_e", newest.minusMinutes(30), interactionCount = 5L)
        val tiedHigherCountEarlierToken = candidate(PRODUCT_VIEW, "p_d", newest.minusMinutes(30), interactionCount = 5L)

        assertThat(
            RetailerEngagementSignalRanker.rank(
                listOf(olderView, tiedLowerCount, tiedHigherCountLaterToken, newestView, tiedHigherCountEarlierToken),
                now,
            ),
        ).containsExactly(newestView, tiedHigherCountEarlierToken, tiedHigherCountLaterToken, tiedLowerCount, olderView)
    }

    private fun candidate(
        actionType: RetailerEngagementActionType,
        entityToken: String,
        lastOccurredAt: DateTime,
        interactionCount: Long = 1L,
    ): RetailerEngagementSignalCandidate = RetailerEngagementSignalCandidate(
        retailerToken = retailerToken,
        actionType = actionType,
        entityToken = entityToken,
        isRepeatInteraction = false,
        interactionCount = interactionCount,
        lastOccurredAt = lastOccurredAt,
        brandToken = brandToken,
        cartToken = cartToken,
    )
}
