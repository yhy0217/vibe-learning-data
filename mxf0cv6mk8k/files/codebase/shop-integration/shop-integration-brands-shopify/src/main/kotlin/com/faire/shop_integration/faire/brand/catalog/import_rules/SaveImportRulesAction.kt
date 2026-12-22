package com.faire.shop_integration.faire.brand.catalog.import_rules

import com.faire.BaseUrlSubdomain
import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.Subdomain
import com.faire.core.logging.LogRequest
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.SaveImportRulesRequest
import com.faire.shop_integration.SaveImportRulesResponse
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
@TagProductArea(ProductArea.BRAND_SHOPIFY_PREFERENCES)
internal class SaveImportRulesAction @Inject constructor(
    private val importRulesService: ImportRulesService,
    private val linkScoping: BrandLinkScoping,
) : WebAction {
    @Post("$SHOPIFY_SALES_CHANNEL_PATH/import-rules")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    @LogRequest
    fun saveImportRulesForShopifySalesChannel(
        @RequestBody request: SaveImportRulesRequest,
    ): SaveImportRulesResponse {
        val importRules = request.importRules ?: throw badRequest("importRules is required")
        val savedImportRules = try {
            importRulesService.save(linkScoping.brandLinkId, importRules)
        } catch (e: ImportRulesValidationException) {
            throw badRequest(e.message)
        }
        return SaveImportRulesResponse(importRules = savedImportRules)
    }
}
