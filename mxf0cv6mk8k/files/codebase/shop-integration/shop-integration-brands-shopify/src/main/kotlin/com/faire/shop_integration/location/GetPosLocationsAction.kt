package com.faire.shop_integration.location

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.persistence.Transactor
import com.faire.proto.data.UserRole
import com.faire.shop_integration.PosLocationsResponse
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.syncpos.common.persistence.PosLocationQueries
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Authenticated
import misk.web.Get
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.jetbrains.annotations.VisibleForTesting

@Singleton
@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
internal class GetPosLocationsAction @Inject constructor(
    private val brandLinkScoping: BrandLinkScoping,
    private val transactor: Transactor,
) : WebAction {

    @Get("$API_BRAND_PATH/pos-locations")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @UserSession(allowedRoles = [UserRole.MAKER])
    fun getPosLocations(
        @QueryParam("active_only") activeOnly: Boolean?,
    ): PosLocationsResponse {
        return handleRequest(activeOnly)
    }

    @Get("$SHOPIFY_SALES_CHANNEL_PATH/pos-locations")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    fun getPosLocationsForShopifySalesChannel(
        @QueryParam("active_only") activeOnly: Boolean?,
    ): PosLocationsResponse {
        return handleRequest(activeOnly)
    }

    @VisibleForTesting
    fun handleRequest(activeOnly: Boolean?): PosLocationsResponse {
        val locations = transactor.callPrimaryReadOnly { session ->
            if (activeOnly == true) {
                PosLocationQueries.findActiveLocations(session, brandLinkScoping.posLinkId)
            } else {
                PosLocationQueries.getNonDeletedLocationsByPosLinkId(session, brandLinkScoping.posLinkId)
            }.map { it.toWire() }
        }

        return PosLocationsResponse(locations)
    }
}
