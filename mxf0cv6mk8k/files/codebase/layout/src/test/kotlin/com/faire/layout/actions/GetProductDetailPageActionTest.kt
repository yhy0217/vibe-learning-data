package com.faire.layout.actions

import com.faire.app.AppHeaders
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.inject.ActionScoper
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.requests.QueryParameters
import com.faire.core.requests.RequestCookie
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionDataProvider
import com.faire.core.wire.WireFilterExecutor
import com.faire.layout.LayoutProductDetailPageSettings.ENABLE_PRODUCT_DETAIL_PAGE_LAYOUT_260630
import com.faire.pdp.producers.ClientVerticalImageryResolver.CLIENT_WIDTH_COOKIE
import com.faire.product_detail_page.ProductDetailPageLayoutFetcher
import com.faire.proto.data.ProductPageResponse
import com.faire.settings.Settings
import com.google.inject.Key
import io.mockk.every
import io.mockk.mockk
import misk.inject.toKey
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.Optional

private const val FILTERED_REQUEST_ID = "filtered"
private val PRODUCT_TOKEN = Token.generate<PRODUCT>()
private val FETCHED = ProductPageResponse(requestId = "fetched")

private fun ambientRequestInformation(
    appOs: String? = AppHeaders.APP_OS_ANDROID,
    cookies: List<RequestCookie> = listOf(),
): RequestInformation {
    val headers = Headers.Builder()
    if (appOs != null) {
        headers.set(AppHeaders.APP_OS, appOs)
    }
    return RequestInformation(
        method = "GET",
        headers = headers.build(),
        decodedQueryParams = QueryParameters.EMPTY,
        rawQueryString = null,
        ipAddress = null,
        currentUrl = "https://www.faire.com/api/v3/layout/product-detail-page".toHttpUrl(),
        userAgent = null,
        cookies = cookies,
    )
}

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class GetProductDetailPageActionTest {

    private val productDetailPageLayoutFetcher = mockk<ProductDetailPageLayoutFetcher> {
        every { fetch(PRODUCT_TOKEN) } returns FETCHED
    }
    private val sessionData = FakeRetailerSessionData(retailerToken = Token.generate<RETAILER>())
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val settings = mockk<Settings>()
    private val wireFilterExecutor = mockk<WireFilterExecutor> {
        every { filterMessage(any<ProductPageResponse>(), any(), any()) } answers {
            firstArg<ProductPageResponse>().copy(requestId = FILTERED_REQUEST_ID)
        }
    }
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val actionScoper = mockk<ActionScoper>()

    private val action = GetProductDetailPageAction(
        productDetailPageLayoutFetcher = productDetailPageLayoutFetcher,
        sessionDataProvider = sessionDataProvider,
        settings = settings,
        wireFilterExecutor = wireFilterExecutor,
        originatingClientRequestOverrides = OriginatingClientRequestOverrides(actionScopedRequestInformation, actionScoper),
    )

    @Test
    fun `the client endpoint serves the page when the rollout gate is on`() {
        givenSession(gateEnabled = true)

        assertThat(action.apiGetProduct(PRODUCT_TOKEN)).isEqualTo(FETCHED)
    }

    @Test
    fun `the client endpoint serves an empty response when the rollout gate is off`() {
        givenSession(gateEnabled = false)

        assertThat(action.apiGetProduct(PRODUCT_TOKEN)).isEqualTo(ProductPageResponse())
    }

    @Test
    fun `the client endpoint serves an empty response when there is no session`() {
        every { sessionDataProvider.get() } returns null

        assertThat(action.apiGetProduct(PRODUCT_TOKEN)).isEqualTo(ProductPageResponse())
    }

    @Test
    fun `the backend caller path serves the wire-filtered page with the rollout gate off`() {
        givenSession(gateEnabled = false)

        assertThat(action.fetchForBackendCaller(PRODUCT_TOKEN))
            .isEqualTo(FETCHED.copy(requestId = FILTERED_REQUEST_ID))
    }

    @Test
    fun `the backend caller path serves the wire-filtered page when there is no session`() {
        every { sessionDataProvider.get() } returns null

        assertThat(action.fetchForBackendCaller(PRODUCT_TOKEN))
            .isEqualTo(FETCHED.copy(requestId = FILTERED_REQUEST_ID))
    }

    @Test
    fun `falls back without an override when there is no ambient request information`() {
        every { actionScopedRequestInformation.getIfInScope() } returns null

        assertThat(
            action.fetchForBackendCaller(PRODUCT_TOKEN, clientWidthCookie = "390", userAgent = "iPhone", appOs = ""),
        ).isEqualTo(FETCHED.copy(requestId = FILTERED_REQUEST_ID))
    }

    @Test
    fun `overrides ambient request cookies user agent and App-OS for the backend caller path`() {
        every { actionScopedRequestInformation.getIfInScope() } returns ambientRequestInformation()

        val overriddenRequestInformation = overriddenRequestInformationFrom {
            action.fetchForBackendCaller(
                productToken = PRODUCT_TOKEN,
                clientWidthCookie = "390",
                userAgent = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit Mobile",
                appOs = "",
            )
        }

        assertThat(overriddenRequestInformation.isWeb).isTrue()
        assertThat(overriddenRequestInformation.isMobileApp).isFalse()
        assertThat(overriddenRequestInformation.cookies.single { it.name == CLIENT_WIDTH_COOKIE }.value)
            .isEqualTo("390")
        assertThat(overriddenRequestInformation.userAgent!!.value).contains("iPhone")
    }

    @Test
    fun `replaces an existing App-OS header and keeps the ambient request's other headers`() {
        val ambient = ambientRequestInformation(appOs = AppHeaders.APP_OS_ANDROID)
        every { actionScopedRequestInformation.getIfInScope() } returns ambient.copy(
            headers = ambient.headers.newBuilder().add("X-Other", "value").build(),
        )

        val overriddenRequestInformation = overriddenRequestInformationFrom {
            action.fetchForBackendCaller(productToken = PRODUCT_TOKEN, appOs = AppHeaders.APP_OS_IOS)
        }

        assertThat(overriddenRequestInformation.headers.values(AppHeaders.APP_OS)).containsExactly(AppHeaders.APP_OS_IOS)
        assertThat(overriddenRequestInformation.getHeader("X-Other")).isEqualTo("value")
    }

    @Test
    fun `replaces an existing client-width cookie when an override is provided`() {
        every { actionScopedRequestInformation.getIfInScope() } returns ambientRequestInformation(
            cookies = listOf(RequestCookie(CLIENT_WIDTH_COOKIE, "1200")),
        )

        val overriddenRequestInformation = overriddenRequestInformationFrom {
            action.fetchForBackendCaller(productToken = PRODUCT_TOKEN, clientWidthCookie = "390")
        }

        assertThat(overriddenRequestInformation.cookies.map { it.name to it.value })
            .containsExactly(CLIENT_WIDTH_COOKIE to "390")
    }

    private fun givenSession(gateEnabled: Boolean) {
        every { sessionDataProvider.get() } returns sessionData
        every { settings.get(sessionData, ENABLE_PRODUCT_DETAIL_PAGE_LAYOUT_260630) } returns gateEnabled
    }

    private fun overriddenRequestInformationFrom(block: () -> Unit): RequestInformation {
        var overridingData: Map<Key<*>, Any?>? = null
        every {
            actionScoper.executeWithOverridingData(any(), any<() -> Any?>())
        } answers {
            overridingData = firstArg()
            FETCHED.copy(requestId = FILTERED_REQUEST_ID)
        }

        block()

        val key = typeLiteral<Optional<RequestInformation>>().toKey()
        val optional = overridingData!!.getValue(key)
        check(optional is Optional<*>) { "expected Optional RequestInformation override" }
        val requestInformation = optional.orElse(null)
        check(requestInformation is RequestInformation) { "expected RequestInformation override" }
        return requestInformation
    }
}
