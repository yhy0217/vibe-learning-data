package com.faire.shop_integration.fsl_settings

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.api.requireRequest
import com.faire.core.logging.LogRequest
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.BatchAssignShopifyFslSettingRequest
import com.faire.shop_integration.BatchAssignShopifyFslSettingResponse
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Authenticated
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal class BatchAssignShopifyFslSettingAction @Inject constructor(
    private val brandLinkScoping: BrandLinkScoping,
    private val batchAssignShopifyFslSettingService: BatchAssignShopifyFslSettingService,
) : WebAction {
    @Post("$SHOPIFY_SALES_CHANNEL_PATH/fsl-settings/batch-assign")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    @LogRequest
    fun batchAssign(
        @RequestBody request: BatchAssignShopifyFslSettingRequest,
    ): BatchAssignShopifyFslSettingResponse {
        requireRequest(request.assignments.isNotEmpty()) { "assignments cannot be empty" }

        batchAssignShopifyFslSettingService.batchAssign(
            brandToken = brandLinkScoping.faireBrandToken,
            assignments = request.assignments,
        )

        return BatchAssignShopifyFslSettingResponse()
    }
}
