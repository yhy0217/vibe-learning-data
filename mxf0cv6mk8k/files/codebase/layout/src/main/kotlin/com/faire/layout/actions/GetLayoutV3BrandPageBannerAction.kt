package com.faire.layout.actions

import com.faire.api.requireRequest
import com.faire.brand_view.BrandViewBannerResponse
import com.faire.brand_view.BrandViewBannerResponse.Surface
import com.faire.common.TokenType.BRAND
import com.faire.common.isValidTokenOf
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.layout.brand_page.banner.BrandPageBannerResolver
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.testing.OpenForTesting
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
@OpenForTesting
internal class GetLayoutV3BrandPageBannerAction @Inject constructor(
    private val brandPageBannerResolver: BrandPageBannerResolver,
) : WebAction {

    @Get("/api/v3/layout/brand-page/{brand_token}/banner")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowPublic = true)
    @EndpointPriority(Priority.LOW)
    @MonitorLatency
    fun apiGetBrandPageBanner(
        @PathParam("brand_token") brandToken: String,
        @QueryParam("surface") surface: Surface?,
    ): BrandViewBannerResponse {
        requireRequest(brandToken.isValidTokenOf(BRAND)) { "Invalid brandToken format" }

        return brandPageBannerResolver.getBanner(
            brandToken = brandToken.toToken<BRAND>(),
            surface = surface?.takeUnless { it == Surface.SURFACE_UNKNOWN } ?: Surface.BRAND_PAGE,
        )
    }
}
