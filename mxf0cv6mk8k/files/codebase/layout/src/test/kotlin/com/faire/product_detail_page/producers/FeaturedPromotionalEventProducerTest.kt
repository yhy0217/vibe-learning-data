package com.faire.product_detail_page.producers

import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.promotional_events.PromotionalEventsService
import com.faire.promotional_events.TokenForPromotionalEvent
import faire.promotional_events.FeaturedPromotionalEvent
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class FeaturedPromotionalEventProducerTest {
    private val promotionalEventsService = mockk<PromotionalEventsService>()

    private val producer = FeaturedPromotionalEventProducer(promotionalEventsService = promotionalEventsService)

    @Test
    fun `returns the featured promotional event for the session's retailer token`() {
        val sessionRetailerToken = "r_retailer".toToken<RETAILER>()
        val sessionData = mockk<SessionData> {
            every { retailerToken } returns sessionRetailerToken
        }
        val featuredPromotionalEvent = mockk<FeaturedPromotionalEvent>()
        every {
            promotionalEventsService.getFeaturedPromotionalEvent(
                TokenForPromotionalEvent.fromNullableRetailerToken(sessionRetailerToken),
            )
        } returns featuredPromotionalEvent

        assertThat(producer.produces(sessionData)).isEqualTo(featuredPromotionalEvent)
    }

    @Test
    fun `returns null when there is no featured promotional event`() {
        val sessionData = mockk<SessionData> {
            every { retailerToken } returns null
        }
        every {
            promotionalEventsService.getFeaturedPromotionalEvent(TokenForPromotionalEvent.fromNullableRetailerToken(null))
        } returns null

        assertThat(producer.produces(sessionData)).isNull()
    }
}
