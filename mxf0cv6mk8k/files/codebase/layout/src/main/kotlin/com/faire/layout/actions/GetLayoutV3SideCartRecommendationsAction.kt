package com.faire.layout.actions

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.requireRequestNotNull
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.layout.cart.SideCartRecommendationsResponse
import com.faire.layout.cart.SideCartRecommendationsService
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.testing.OpenForTesting
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
@OpenForTesting
internal class GetLayoutV3SideCartRecommendationsAction @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val sideCartRecommendationsService: SideCartRecommendationsService,
) : WebAction {
    @Get("/api/v3/layout/side-cart/recommendations")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.NORMAL)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @MonitorLatency
    fun apiSideCartRecommendations(
        @QueryParam("brandToken") brandToken: Token<BRAND>?,
        @QueryParam("productSurfaceContainer") productSurfaceContainer: ProductSurfaceContainer?,
        @QueryParam("productContainerVariant") productContainerVariant: ProductContainerVariant?,
    ): SideCartRecommendationsResponse {
        requireRequestNotNull(brandToken) { "brandToken is required" }

        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get()) ?: throw notFound()

        return sideCartRecommendationsService.getSideCartRecommendations(
            retailerToken = retailerSessionData.retailerToken,
            brandToken = brandToken,
            productSurfaceContainer = productSurfaceContainer,
            productContainerVariant = productContainerVariant,
        )
    }
}
