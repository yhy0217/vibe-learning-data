package com.faire.pdp.producers.suggested_orders

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.events.EventRecorder
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersSectionOutput.VariantUpsellEligibility
import com.faire.proto.data.RecordClientEventRequest
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val REQUEST_ID = "request_id"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class VariantUpsellEligibleRecorderTest {
    private val sessionData = FakeRetailerSessionData(retailerToken = Token.generate())
    private val productToken = Token.generate<PRODUCT>()
    private val recordedEvents = mutableListOf<RecordClientEventRequest>()
    private val eventRecorder = mockk<EventRecorder> {
        every { recordPeteEvent(sessionData = sessionData, request = capture(recordedEvents), clientInitiated = false) } returns
            true
    }
    private val recorder = VariantUpsellEligibleRecorder(eventRecorder)

    @Test
    fun `records the eligible event with the product, request id and whether the upsell is shown`() {
        recorder.record(
            sessionData = sessionData,
            requestId = REQUEST_ID,
            eligibility = VariantUpsellEligibility(productToken = productToken, isShown = false),
        )

        with(recordedEvents.single()) {
            assertThat(eventKey).isEqualTo("product_page-product_info_variant_upsell_eligible-action_category_other")
            assertThat(parameterTokens).containsExactly(productToken.id, REQUEST_ID, "false")
        }
    }
}
