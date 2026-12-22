package com.faire.product_detail_page.producers

import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.NullablePromotionalEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.data.CurrentPromotionalEventResponse
import faire.promotional_events.FeaturedPromotionalEvent
import faire.promotional_events.FeaturedPromotionalEvent.RetailerFeatures
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class NextOrActivePromotionalEventProducerTest {
    private val nextOrActivePromotionalEventFetcher = mockk<NextOrActivePromotionalEventFetcher>()

    private val producer = NextOrActivePromotionalEventProducer(
        nextOrActivePromotionalEventFetcher = nextOrActivePromotionalEventFetcher,
    )

    private val activeEvent = NullablePromotionalEvent.PromotionalEvent(
        isInsiderEarlyAccess = false,
        hasEnded = false,
        response = mockk<CurrentPromotionalEventResponse>(),
        type = PromotionalEventType.FAIRE_MARKET_JANUARY_2026,
        eventName = "Active Market",
        insiderEarlyAccessStartAt = null,
        startAt = DateTime(2026, 1, 5, 0, 0),
        endAt = DateTime(2026, 1, 12, 0, 0),
        isShowtimeForRetailer = true,
        brandPortalLaunchTime = null,
    )

    private val nextEvent = activeEvent.copy(
        eventName = "Next Market",
        startAt = DateTime(2026, 2, 5, 0, 0),
        endAt = DateTime(2026, 2, 12, 0, 0),
        isShowtimeForRetailer = false,
    )

    @Test
    fun `returns null when featuredPromotionalEvent is null`() {
        assertThat(producer.produces(featuredPromotionalEvent = null)).isNull()
    }

    @Test
    fun `returns null when retailerFeatures is null`() {
        val featuredPromotionalEvent = FeaturedPromotionalEvent(retailerFeatures = null)

        assertThat(producer.produces(featuredPromotionalEvent)).isNull()
    }

    @Test
    fun `returns null when shouldLoadUpcomingPromos is false`() {
        val featuredPromotionalEvent = FeaturedPromotionalEvent(
            retailerFeatures = RetailerFeatures(shouldLoadUpcomingPromos = false),
        )

        assertThat(producer.produces(featuredPromotionalEvent)).isNull()
    }

    @Test
    fun `returns the active promotional event when shouldLoadUpcomingPromos is true`() {
        val featuredPromotionalEvent = FeaturedPromotionalEvent(
            retailerFeatures = RetailerFeatures(shouldLoadUpcomingPromos = true),
        )
        every {
            nextOrActivePromotionalEventFetcher.getNextOrActive()
        } returns NullablePromotionalEvent(activeEvent)

        assertThat(producer.produces(featuredPromotionalEvent)).isEqualTo(activeEvent)
    }

    @Test
    fun `returns the next promotional event when shouldLoadUpcomingPromos is true`() {
        val featuredPromotionalEvent = FeaturedPromotionalEvent(
            retailerFeatures = RetailerFeatures(shouldLoadUpcomingPromos = true),
        )
        every {
            nextOrActivePromotionalEventFetcher.getNextOrActive()
        } returns NullablePromotionalEvent(nextEvent)

        assertThat(producer.produces(featuredPromotionalEvent)).isEqualTo(nextEvent)
    }

    @Test
    fun `returns null when shouldLoadUpcomingPromos is true but there is no next or active event`() {
        val featuredPromotionalEvent = FeaturedPromotionalEvent(
            retailerFeatures = RetailerFeatures(shouldLoadUpcomingPromos = true),
        )
        every {
            nextOrActivePromotionalEventFetcher.getNextOrActive()
        } returns NullablePromotionalEvent(null)

        assertThat(producer.produces(featuredPromotionalEvent)).isNull()
    }
}
