package com.faire.pdp.margin_flag

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.events.EventRecorder
import com.faire.proto.data.PdpMarginFlag
import com.faire.proto.data.RecordClientEventRequest
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class GoodMarginFlagQualifiedRecorderTest {
    private val sessionData = FakeRetailerSessionData(retailerToken = Token.generate())
    private val productToken = Token.generate<PRODUCT>()
    private val optionToken = Token.generate<PRODUCT_OPTION>()
    private val flag = PdpMarginFlag(
        bannerText = "62% gross margin, above category median",
        optionMarginPct = 62.5,
        categoryMedianMarginPct = 55.0,
        marginGapPts = 7.5,
        categoryName = "Candles",
        peerLevel = PdpMarginFlag.PeerLevel.C3,
    )
    private val recordedEvents = mutableListOf<RecordClientEventRequest>()
    private val eventRecorder = mockk<EventRecorder> {
        every {
            recordPeteEvent(sessionData = sessionData, request = capture(recordedEvents), clientInitiated = false)
        } returns true
    }
    private val recorder = GoodMarginFlagQualifiedRecorder(eventRecorder)

    @Test
    fun `records the qualifying option with its market, margin, median and arm`() {
        record(flagReturned = false)

        with(recordedEvents.single()) {
            assertThat(eventKey).isEqualTo("product_page-margin_flag_eligible-action_category_other")
            assertThat(parameterTokens).containsExactly(
                productToken.id,
                optionToken.id,
                "EUROPEAN_UNION",
                "62.5",
                "55.0",
                "7.5",
                "C3",
                "Candles",
                "false",
            )
        }
    }

    @Test
    fun `does not throw when recording fails`() {
        every { eventRecorder.recordPeteEvent(any(), any(), any()) } throws IllegalStateException("recorder down")

        assertThatCode { record(flagReturned = true) }.doesNotThrowAnyException()
    }

    private fun record(flagReturned: Boolean) {
        recorder.record(
            sessionData = sessionData,
            productToken = productToken,
            optionToken = optionToken,
            market = GoodMarginFlagMarket.EUROPEAN_UNION,
            flag = flag,
            flagReturned = flagReturned,
        )
    }
}
