package com.faire.shop_integration.faire.brand.order_match

import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.shop_integration.BrandOrderMatchDetailsRequest
import com.faire.shop_integration.BrandOrderMatchDetailsResponse
import com.faire.shop_integration.link.brand.BrandLinkManager
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.BadRequestException
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
internal class GetBrandOrderMatchDetailsAction @Inject constructor(
    private val brandLinkManager: BrandLinkManager,
    private val brandOrderMatchDetailsService: BrandOrderMatchDetailsService,
) : WebAction {

    @Post("$API_BRAND_PATH/order_match_details")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @LogRequest
    fun handleRequest(
        @RequestBody request: BrandOrderMatchDetailsRequest,
    ): BrandOrderMatchDetailsResponse {
        brandLinkManager.verifyStateIsLinked()

        if (request.brand_order_tokens.isEmpty()) {
            throw BadRequestException("brand_order_tokens is required")
        }

        val matchDetailsMap = brandOrderMatchDetailsService.findBrandOrderMatchDetails(
            request.brand_order_tokens.map { it.toToken() },
        )

        return BrandOrderMatchDetailsResponse(brand_order_match_details_map = matchDetailsMap)
    }
}
