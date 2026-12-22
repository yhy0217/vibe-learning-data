package com.faire.layout.actions

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.ApiException.Companion.unauthorized
import com.faire.api.requireRequestNotNull
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.layout.CartRecommendationSetting.CART_LIST_RECOMMENDATIONS_API_ENABLED_260831
import com.faire.layout.CartRecommendationSetting.CART_PAGE_REORDER_CAROUSEL_API_ENABLED_260624
import com.faire.layout.cart.CartDetailsPageLayoutFetcher
import com.faire.layout.cart.CartRecommendationsLayoutFetcher
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.data.ViewLayout
import com.faire.settings.Settings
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
internal class GetLayoutV3CartAction @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val cartDetailsPageLayoutFetcher: CartDetailsPageLayoutFetcher,
    private val cartRecommendationsLayoutFetcher: CartRecommendationsLayoutFetcher,
    private val settings: Settings,
) : WebAction {
    @Get("/api/v3/layout/cart/details")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @MonitorLatency
    fun apiCartDetailsSDUI(
        @QueryParam("brandToken") brandToken: Token<BRAND>?,
    ): ViewLayout {
        requireRequestNotNull(brandToken) { "brandToken is required" }

        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get()) ?: throw notFound()
        if (!settings.get(retailerSessionData, CART_PAGE_REORDER_CAROUSEL_API_ENABLED_260624)) {
            return ViewLayout()
        }

        return cartDetailsPageLayoutFetcher.getPage(
            retailerToken = retailerSessionData.retailerToken,
            brandToken = brandToken,
        )
    }

    @Get("/api/v3/layout/cart/list")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @MonitorLatency
    fun apiCartListSDUI(): ViewLayout {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get()) ?: throw unauthorized()
        if (!settings.get(retailerSessionData, CART_LIST_RECOMMENDATIONS_API_ENABLED_260831)) {
            return ViewLayout()
        }

        return cartRecommendationsLayoutFetcher.getPage(retailerToken = retailerSessionData.retailerToken)
    }
}
