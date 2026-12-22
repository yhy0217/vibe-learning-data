package com.faire.shop_integration.faire.brand.product_match

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.logging.LogRequest
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.shop_integration.BrandMatchRequest
import com.faire.shop_integration.RetailerPosMatchResponse
import com.faire.shop_integration.link.brand.BrandLinkManager
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.BadRequestException
import misk.security.authz.Authenticated
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.jetbrains.annotations.VisibleForTesting

@Singleton
@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
internal class BrandProductOptionMatchAction @Inject constructor(
    private val brandLinkManager: BrandLinkManager,
    private val brandProductOptionMatcher: BrandProductOptionMatcher,
) : WebAction {

    /**
     * don't add code here, all the functionality should be in [handleRequest]
     */
    @Post("$API_BRAND_PATH/product-option/match")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @LogRequest
    fun match(@RequestBody request: BrandMatchRequest): RetailerPosMatchResponse {
        return handleRequest(request)
    }

    /**
     * don't add code here, all the functionality should be in [handleRequest]
     */
    @Post("$SHOPIFY_SALES_CHANNEL_PATH/product-option/match")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    @LogRequest
    fun matchSalesChannel(@RequestBody request: BrandMatchRequest): RetailerPosMatchResponse {
        return handleRequest(request)
    }

    @VisibleForTesting
    internal fun handleRequest(request: BrandMatchRequest): RetailerPosMatchResponse {
        validateRequest(request)

        brandProductOptionMatcher.matchAllManually(request.matches)

        return RetailerPosMatchResponse()
    }

    private fun validateRequest(request: BrandMatchRequest) {
        if (request.matches.isEmpty()) {
            throw BadRequestException("no matches")
        }
        if (request.matches.any { it.faire_option_token == null }) {
            throw BadRequestException("faire_option_token must be included in request")
        }
        if (request.matches.any { it.match_status == null }) {
            throw BadRequestException("match_status must be included in request")
        }
        brandLinkManager.verifyStateIsLinked()
    }
}
