package com.faire.layout.actions

import com.faire.brand_page.LayoutBrandPageHeaderProducerGraph
import com.faire.brand_page.LayoutBrandPageHeaderWithPromoCardsProducerGraph
import com.faire.brand_view.BrandViewHeaderResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.search.settings.BrandPageCategoryNavigationUxEligibility
import com.faire.settings.Settings
import com.faire.testing.OpenForTesting
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
@OpenForTesting
internal class GetLayoutV3BrandPageHeaderAction @Inject constructor(
    private val settings: Settings,
    private val sessionDataProvider: SessionDataProvider,
    private val layoutBrandPageHeaderProducerGraph: LayoutBrandPageHeaderProducerGraph,
    private val layoutBrandPageHeaderWithPromoCardsProducerGraph: LayoutBrandPageHeaderWithPromoCardsProducerGraph,
) : WebAction {

    @Get("/api/v3/layout/brand-page/{brand_token}/header")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ALL])
    @EndpointPriority(Priority.CRITICAL)
    @MonitorLatency
    fun apiGetBrandPageHeader(
        @PathParam("brand_token") brandToken: Token<BRAND>,
    ): BrandViewHeaderResponse {
        val categoryNavigationEnabled = BrandPageCategoryNavigationUxEligibility.isEnabled(
            settings = settings,
            sessionData = sessionDataProvider.getOrThrow(),
        )

        return if (categoryNavigationEnabled) {
            layoutBrandPageHeaderWithPromoCardsProducerGraph.getHeader(brandToken)
        } else {
            layoutBrandPageHeaderProducerGraph.getHeader(brandToken)
        }
    }
}
