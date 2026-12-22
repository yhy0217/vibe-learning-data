package com.faire.layout.actions

import com.faire.app.AppHeaders
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.inject.ActionScoper
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.requests.QueryParameters
import com.faire.core.session.RequestInformation
import com.faire.layout.browse_landing_page.BrowseTabCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.BrowseLandingPageLayoutRequest
import com.faire.proto.data.ViewLayout
import com.google.inject.Key
import io.mockk.every
import io.mockk.mockk
import misk.inject.toKey
import misk.scope.ActionScoped
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.Optional

@Suppress("DEPRECATION")
private fun requestInformationWithAppOs(appOs: String?): RequestInformation {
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
        currentUrl = "https://www.faire.com/api/v3/layout/browse-tab".toHttpUrl(),
        userAgent = null,
        cookies = listOf(),
    )
}

@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
internal class GetLayoutV3BrowseTabActionTest {
    private val contextProvider = mockk<ActionScoped<LayoutCompilerContext>>()
    private val browseTabCompiler = mockk<BrowseTabCompiler>()
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val actionScoper = mockk<ActionScoper>()

    private val action = GetLayoutV3BrowseTabAction(
        contextProvider = contextProvider,
        browseTabCompiler = browseTabCompiler,
        originatingClientRequestOverrides = OriginatingClientRequestOverrides(actionScopedRequestInformation, actionScoper),
    )

    private val retailerToken: Token<RETAILER> = "r_test".toToken()
    private val response = ViewLayout(id = "view-layout-1")

    private fun stubRetailerContext() {
        val context = mockk<LayoutCompilerContext>(relaxed = true)
        every { context.retailerTokenOptional } returns retailerToken
        every { contextProvider.get() } returns context
        every {
            browseTabCompiler.getSDUIPage(request = BrowseLandingPageLayoutRequest(), identifier = retailerToken.id)
        } returns response
    }

    @Test
    fun `delegates to the compiler and returns its result`() {
        stubRetailerContext()

        val result = action.apiGetBrowseTabSDUI(appOsOverride = null)

        assertThat(result).isEqualTo(response)
    }

    @Test
    fun `returns an empty ViewLayout without calling the compiler when there is no retailer`() {
        val context = mockk<LayoutCompilerContext>(relaxed = true)
        every { context.retailerTokenOptional } returns null
        every { contextProvider.get() } returns context

        val result = action.apiGetBrowseTabSDUI(appOsOverride = null)

        assertThat(result).isEqualTo(ViewLayout())
    }

    @Test
    fun `does not touch ambient request information when the override is null`() {
        stubRetailerContext()
        every { actionScopedRequestInformation.getIfInScope() } throws IllegalStateException("must not be called")

        val result = action.apiGetBrowseTabSDUI(appOsOverride = null)

        assertThat(result).isEqualTo(response)
    }

    @Test
    fun `falls back to delegating without an override when there is no ambient request information`() {
        stubRetailerContext()
        every { actionScopedRequestInformation.getIfInScope() } returns null

        val result = action.apiGetBrowseTabSDUI(appOsOverride = "android")

        assertThat(result).isEqualTo(response)
    }

    @Test
    fun `overrides a web ambient request's App-OS header to the given platform`() {
        every { actionScopedRequestInformation.getIfInScope() } returns requestInformationWithAppOs(appOs = null)

        val overriddenRequestInformation = overriddenRequestInformationFrom {
            action.apiGetBrowseTabSDUI(appOsOverride = "ios")
        }

        assertThat(overriddenRequestInformation.appOS).isEqualTo("ios")
        assertThat(overriddenRequestInformation.isIosApp).isTrue()
        assertThat(overriddenRequestInformation.isAndroidApp).isFalse()
    }

    @Test
    fun `clears a mobile ambient request's App-OS header when the override is explicitly empty`() {
        every {
            actionScopedRequestInformation.getIfInScope()
        } returns requestInformationWithAppOs(appOs = AppHeaders.APP_OS_ANDROID)

        val overriddenRequestInformation = overriddenRequestInformationFrom {
            action.apiGetBrowseTabSDUI(appOsOverride = "")
        }

        assertThat(overriddenRequestInformation.appOS).isNull()
        assertThat(overriddenRequestInformation.isMobileApp).isFalse()
    }

    @Test
    fun `replaces a mobile ambient request's App-OS header and keeps its other headers`() {
        val ambientRequestInformation = requestInformationWithAppOs(appOs = AppHeaders.APP_OS_ANDROID)
        every { actionScopedRequestInformation.getIfInScope() } returns ambientRequestInformation.copy(
            headers = ambientRequestInformation.headers.newBuilder().add("X-Other", "value").build(),
        )

        val overriddenRequestInformation = overriddenRequestInformationFrom {
            action.apiGetBrowseTabSDUI(appOsOverride = AppHeaders.APP_OS_IOS)
        }

        assertThat(overriddenRequestInformation.headers.values(AppHeaders.APP_OS)).containsExactly(AppHeaders.APP_OS_IOS)
        assertThat(overriddenRequestInformation.getHeader("X-Other")).isEqualTo("value")
    }

    @Test
    fun `overriding preserves the rest of the ambient request's headers`() {
        every { actionScopedRequestInformation.getIfInScope() } returns requestInformationWithAppOs(appOs = null)

        val overriddenRequestInformation = overriddenRequestInformationFrom {
            action.apiGetBrowseTabSDUI(appOsOverride = "android")
        }

        assertThat(overriddenRequestInformation.method).isEqualTo("GET")
    }

    @Suppress("UNCHECKED_CAST")
    private fun overriddenRequestInformationFrom(block: () -> Unit): RequestInformation {
        var overridingData: Map<Key<*>, Any?>? = null
        every {
            actionScoper.executeWithOverridingData(any(), any<() -> Any?>())
        } answers {
            overridingData = firstArg()
            response
        }

        block()

        val key = typeLiteral<Optional<RequestInformation>>().toKey()
        return (overridingData!![key] as Optional<RequestInformation>).get()
    }
}
