package com.faire.pdp.producers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.requests.RequestCookie
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.useragent.UserAgent
import com.faire.pdp.PdpSetting.MOBILE_PDP_VERTICAL_IMAGE_RATIO_260929
import com.faire.pdp.producers.ClientVerticalImageryResolver.CLIENT_WIDTH_COOKIE
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val IPHONE_SAFARI =
    "Mozilla/5.0 (iPhone; CPU iPhone OS 17_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) " +
        "Version/17.5 Mobile/15E148 Safari/604.1"
private const val ANDROID_PHONE_CHROME =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/124.0.0.0 Mobile Safari/537.36"
private const val IPAD_SAFARI =
    "Mozilla/5.0 (iPad; CPU OS 17_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) " +
        "Version/17.5 Mobile/15E148 Safari/604.1"
private const val ANDROID_TABLET_CHROME =
    "Mozilla/5.0 (Linux; Android 14; SM-X710) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/124.0.0.0 Safari/537.36"
private const val MAC_SAFARI =
    "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) " +
        "Version/17.5 Safari/605.1.15"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ClientVerticalImageryResolverTest {
    private val settings = mockk<Settings>()

    @Test
    fun `renders vertical imagery when no request is in scope`() {
        assertThat(resolve(requestInformation = null)).isTrue()
    }

    @Test
    fun `web below tablet width renders vertical imagery when MOBILE_PDP_VERTICAL_IMAGE_RATIO_260929 is on`() {
        givenExperiment(enabled = true)

        assertThat(resolve(webRequest(clientWidth = "767", userAgent = MAC_SAFARI))).isTrue()
    }

    @Test
    fun `web below tablet width renders square imagery when MOBILE_PDP_VERTICAL_IMAGE_RATIO_260929 is off`() {
        givenExperiment(enabled = false)

        assertThat(resolve(webRequest(clientWidth = "767", userAgent = MAC_SAFARI))).isFalse()
    }

    @Test
    fun `web below tablet width renders square imagery without a retailer`() {
        givenExperiment(enabled = true)

        assertThat(
            resolve(webRequest(clientWidth = "767", userAgent = MAC_SAFARI), sessionData = session(retailerToken = null)),
        ).isFalse()
    }

    @Test
    fun `web renders vertical imagery when the browser reports a tablet width`() {
        assertThat(resolve(webRequest(clientWidth = "768", userAgent = IPHONE_SAFARI))).isTrue()
    }

    @Test
    fun `web estimates a phone from the user agent without a width cookie`() {
        givenExperiment(enabled = false)

        assertThat(resolve(webRequest(userAgent = IPHONE_SAFARI))).isFalse()
        assertThat(resolve(webRequest(userAgent = ANDROID_PHONE_CHROME))).isFalse()
    }

    @Test
    fun `web renders vertical imagery for a tablet or desktop without a width cookie`() {
        assertThat(resolve(webRequest(userAgent = IPAD_SAFARI))).isTrue()
        assertThat(resolve(webRequest(userAgent = ANDROID_TABLET_CHROME))).isTrue()
        assertThat(resolve(webRequest(userAgent = MAC_SAFARI))).isTrue()
        assertThat(resolve(webRequest(userAgent = null))).isTrue()
    }

    @Test
    fun `web falls back to the user agent when the width cookie is not a positive number`() {
        givenExperiment(enabled = false)

        assertThat(resolve(webRequest(clientWidth = "wide", userAgent = IPHONE_SAFARI))).isFalse()
        assertThat(resolve(webRequest(clientWidth = "0", userAgent = MAC_SAFARI))).isTrue()
    }

    @Test
    fun `tablet and desktop web do not read MOBILE_PDP_VERTICAL_IMAGE_RATIO_260929`() {
        resolve(webRequest(clientWidth = "1024", userAgent = MAC_SAFARI))

        verify(exactly = 0) { settings.get(any<RetailerSessionData>(), MOBILE_PDP_VERTICAL_IMAGE_RATIO_260929) }
    }

    @Test
    fun `web below tablet width reads MOBILE_PDP_VERTICAL_IMAGE_RATIO_260929 without recording assignment`() {
        givenExperiment(enabled = true)

        resolve(webRequest(clientWidth = "390", userAgent = IPHONE_SAFARI))

        verify(exactly = 0) {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), MOBILE_PDP_VERTICAL_IMAGE_RATIO_260929)
        }
    }

    @Test
    fun `an app renders vertical imagery when MOBILE_PDP_VERTICAL_IMAGE_RATIO_260929 is on`() {
        givenExperiment(enabled = true)

        assertThat(resolve(appRequest())).isTrue()
    }

    @Test
    fun `an app renders square imagery when MOBILE_PDP_VERTICAL_IMAGE_RATIO_260929 is off`() {
        givenExperiment(enabled = false)

        assertThat(resolve(appRequest())).isFalse()
    }

    @Test
    fun `an app renders square imagery without a retailer`() {
        assertThat(resolve(appRequest(), sessionData = session(retailerToken = null))).isFalse()
    }

    @Test
    fun `reads MOBILE_PDP_VERTICAL_IMAGE_RATIO_260929 without recording assignment`() {
        givenExperiment(enabled = true)

        resolve(appRequest())

        verify(exactly = 0) {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), MOBILE_PDP_VERTICAL_IMAGE_RATIO_260929)
        }
    }

    private fun resolve(
        requestInformation: RequestInformation?,
        sessionData: SessionData = session(),
    ): Boolean = ClientVerticalImageryResolver.rendersVerticalImagery(
        requestInformation = requestInformation,
        sessionData = sessionData,
        settings = settings,
    )

    private fun webRequest(clientWidth: String? = null, userAgent: String?): RequestInformation =
        mockk<RequestInformation> {
            every { isWeb } returns true
            every { cookies } returns listOfNotNull(clientWidth?.let { RequestCookie(CLIENT_WIDTH_COOKIE, it) })
            every { this@mockk.userAgent } returns userAgent?.let { UserAgent.from(it) }
        }

    private fun appRequest(): RequestInformation = mockk<RequestInformation> {
        every { isWeb } returns false
    }

    private fun givenExperiment(enabled: Boolean) {
        every { settings.get(any<RetailerSessionData>(), MOBILE_PDP_VERTICAL_IMAGE_RATIO_260929) } returns enabled
    }

    private fun session(retailerToken: Token<RETAILER>? = Token.generate()): SessionData =
        mockk<SessionData> { every { this@mockk.retailerToken } returns retailerToken }
}
