package com.faire.layout.actions

import com.faire.api.ApiException.Companion.notFound
import com.faire.brand_page.LayoutBrandPageAboutProducerGraph
import com.faire.brand_view.BrandViewAboutResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.search.settings.BrandPageCategoryNavigationUxSetting.BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514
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
internal class GetLayoutV3BrandPageAboutAction @Inject constructor(
    private val settings: Settings,
    private val sessionDataProvider: SessionDataProvider,
    private val layoutBrandPageAboutProducerGraph: LayoutBrandPageAboutProducerGraph,
) : WebAction {

    @Get("/api/v3/layout/brand-page/{brand_token}/about")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ALL])
    @EndpointPriority(Priority.CRITICAL)
    @MonitorLatency
    fun apiGetBrandPageAbout(
        @PathParam("brand_token") brandToken: Token<BRAND>,
    ): BrandViewAboutResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData)
        if (retailerSessionData != null && !settings.get(retailerSessionData, BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514)) {
            throw notFound()
        }

        return layoutBrandPageAboutProducerGraph.getAbout(brandToken)
    }
}
