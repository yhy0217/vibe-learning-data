package com.faire.shop_integration.faire.brand.order_match

import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.Logger
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.shop_integration.BrandOrderMatchDetailsResponse
import com.faire.shop_integration.SyncBrandOrdersRequest
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.ShopifyBrandOrderPushService
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal class SyncBrandOrderAction @Inject constructor(
    private val shopifyBrandOrderPushService: ShopifyBrandOrderPushService,
) : WebAction {

    @Post("$API_BRAND_PATH/orders/sync")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @LogRequest
    fun handleRequest(
        @RequestBody request: SyncBrandOrdersRequest,
    ): BrandOrderMatchDetailsResponse {
        logger.info { "Will retry ${request.brand_order_tokens}" }

        val matchDetailsMap = shopifyBrandOrderPushService.setManualPushAndGetMatchDetails(
            brandOrderTokens = request.brand_order_tokens.map { it.toToken() },
        )

        return BrandOrderMatchDetailsResponse(brand_order_match_details_map = matchDetailsMap)
    }
}
