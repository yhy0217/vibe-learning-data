package com.faire.pdp.producers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.requests.RequestCookie
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.pdp.PdpSetting.MOBILE_PDP_VERTICAL_IMAGE_RATIO_260929
import com.faire.pdp.producers.ClientVerticalImageryResolver.CLIENT_WIDTH_COOKIE
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ClientRendersVerticalImageryProducerTest {
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val settings = mockk<Settings>()
    private val producer = ClientRendersVerticalImageryProducer(
        actionScopedRequestInformation = actionScopedRequestInformation,
        settings = settings,
    )

    @Test
    fun `renders vertical imagery when no request is in scope`() {
        every { actionScopedRequestInformation.getIfInScope() } returns null

        assertThat(producer.produces(retailerSession())).isTrue()
    }

    @Test
    fun `web below tablet width renders vertical imagery when MOBILE_PDP_VERTICAL_IMAGE_RATIO_260929 is on`() {
        givenWebRequestBelowTabletWidth()
        givenExperiment(enabled = true)

        assertThat(producer.produces(retailerSession())).isTrue()
    }

    @Test
    fun `web below tablet width renders square imagery when MOBILE_PDP_VERTICAL_IMAGE_RATIO_260929 is off`() {
        givenWebRequestBelowTabletWidth()
        givenExperiment(enabled = false)

        assertThat(producer.produces(retailerSession())).isFalse()
    }

    @Test
    fun `an app renders vertical imagery when MOBILE_PDP_VERTICAL_IMAGE_RATIO_260929 is on`() {
        givenAppRequest()
        givenExperiment(enabled = true)

        assertThat(producer.produces(retailerSession())).isTrue()
    }

    @Test
    fun `an app renders square imagery when MOBILE_PDP_VERTICAL_IMAGE_RATIO_260929 is off`() {
        givenAppRequest()
        givenExperiment(enabled = false)

        assertThat(producer.produces(retailerSession())).isFalse()
    }

    private fun givenWebRequestBelowTabletWidth() {
        every { actionScopedRequestInformation.getIfInScope() } returns mockk<RequestInformation> {
            every { isWeb } returns true
            every { cookies } returns listOf(RequestCookie(CLIENT_WIDTH_COOKIE, "390"))
            every { userAgent } returns null
        }
    }

    private fun givenAppRequest() {
        every { actionScopedRequestInformation.getIfInScope() } returns mockk<RequestInformation> {
            every { isWeb } returns false
        }
    }

    private fun givenExperiment(enabled: Boolean) {
        every { settings.get(any<RetailerSessionData>(), MOBILE_PDP_VERTICAL_IMAGE_RATIO_260929) } returns enabled
    }

    private fun retailerSession(retailerToken: Token<RETAILER>? = Token.generate()): SessionData =
        mockk<SessionData> { every { this@mockk.retailerToken } returns retailerToken }
}
