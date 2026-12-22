package com.faire.shop_integration.faire.brand.catalog

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.shop_integration.BrandCatalogImportsResponse
import com.faire.shop_integration.faire.brand.BrandLinkScoping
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
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class GetBrandCatalogImportsAction @Inject constructor(
    private val linkScoping: BrandLinkScoping,
    private val brandCatalogImportService: BrandCatalogImportService,
) : WebAction {

    /**
     * don't add code here, all the functionality should be in [handleRequest]
     */
    @Get("$API_BRAND_PATH/catalog-imports")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @UserSession(allowedRoles = [UserRole.MAKER])
    fun getCatalogImports(
        @QueryParam("maxResults") maxResults: Int = 1,
    ): BrandCatalogImportsResponse {
        return handleRequest(maxResults)
    }

    /**
     * don't add code here, all the functionality should be in [handleRequest]
     */
    @Get("$SHOPIFY_SALES_CHANNEL_PATH/catalog-imports")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    fun getCatalogImportsForShopifySalesChannel(
        @QueryParam("maxResults") maxResults: Int = 1,
    ): BrandCatalogImportsResponse {
        return handleRequest(maxResults)
    }

    @VisibleForTesting
    internal fun handleRequest(maxResults: Int = 1): BrandCatalogImportsResponse {
        val brandToken = linkScoping.faireBrandToken
        val imports = brandCatalogImportService.getCatalogImports(brandToken, maxResults)

        return BrandCatalogImportsResponse(imports)
    }
}
