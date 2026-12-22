package com.faire.layout.actions

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.requests.RequestCookie
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.core.session.useragent.UserAgent
import com.faire.core.wire.WireFilterExecutor
import com.faire.layout.LayoutProductDetailPageSettings.ENABLE_PRODUCT_DETAIL_PAGE_LAYOUT_260630
import com.faire.pdp.producers.ClientVerticalImageryResolver.CLIENT_WIDTH_COOKIE
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.product_detail_page.ProductDetailPageLayoutFetcher
import com.faire.proto.data.ProductPageResponse
import com.faire.proto.data.UserRole
import com.faire.settings.Settings
import com.faire.testing.OpenForTesting
import com.faire.webserver.MonitorLatency
import io.opentracing.noop.NoopTracerFactory
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

private val noopTracer = NoopTracerFactory.create()

@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
@OpenForTesting
internal class GetProductDetailPageAction @Inject constructor(
    private val productDetailPageLayoutFetcher: ProductDetailPageLayoutFetcher,
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
    private val wireFilterExecutor: WireFilterExecutor,
    private val originatingClientRequestOverrides: OriginatingClientRequestOverrides,
) : WebAction {

    @Get("/api/v3/layout/product-detail-page/{product_token}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ALL])
    @RequiredCapabilities([CapabilityEnum.VIEW_PRODUCT])
    @EndpointPriority(priority = Priority.CRITICAL)
    @MonitorLatency
    fun apiGetProduct(
        @PathParam("product_token") productToken: Token<PRODUCT>,
    ): ProductPageResponse {
        val sessionData = sessionDataProvider.get()
        if (sessionData == null || !settings.get(sessionData, ENABLE_PRODUCT_DETAIL_PAGE_LAYOUT_260630)) {
            return ProductPageResponse()
        }

        return productDetailPageLayoutFetcher.fetch(productToken)
    }

    /**
     * The same response [apiGetProduct] serves, without the client-facing rollout gate.
     *
     * [ENABLE_PRODUCT_DETAIL_PAGE_LAYOUT_260630] is exposed to web, iOS and Android, so it cannot also select a
     * shadow-read population: turning it on for one would flip the other. Shadow reads are sampled by the
     * monolith's own setting instead, and reach this path. Leaving the gate in would make every shadow read
     * compare an empty response against the monolith's and diff on every field.
     *
     * [clientWidthCookie], [userAgent], and [appOs] let the monolith thread through the originating browser width
     * cookie (raw, unparsed), User-Agent, and App-OS so Layout's crop decision matches the monolith during shadow
     * reads. Null means unknown (use ambient [RequestInformation]); an empty [appOs] means definitely web.
     */
    fun fetchForBackendCaller(
        productToken: Token<PRODUCT>,
        clientWidthCookie: String? = null,
        userAgent: String? = null,
        appOs: String? = null,
    ): ProductPageResponse {
        return withClientRequestOverrides(
            clientWidthCookie = clientWidthCookie,
            userAgent = userAgent,
            appOs = appOs,
        ) {
            wireFilterExecutor.filterMessage(productDetailPageLayoutFetcher.fetch(productToken), noopTracer)
        }
    }

    private fun <T> withClientRequestOverrides(
        clientWidthCookie: String?,
        userAgent: String?,
        appOs: String?,
        block: () -> T,
    ): T {
        if (clientWidthCookie == null && userAgent == null && appOs == null) return block()

        return originatingClientRequestOverrides.withOverrides(
            appOs = appOs,
            customize = { request ->
                val cookies = request.cookies.filterNot { it.name == CLIENT_WIDTH_COOKIE }
                request.copy(
                    userAgent = userAgent?.let { UserAgent.from(it) } ?: request.userAgent,
                    cookies = cookies + listOfNotNull(clientWidthCookie?.let { RequestCookie(CLIENT_WIDTH_COOKIE, it) }),
                )
            },
            block = block,
        )
    }
}
