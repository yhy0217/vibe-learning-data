package com.faire.shop_integration.faire.brand.catalog

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.core.logging.LogRequest
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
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
import org.jetbrains.annotations.VisibleForTesting

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class CreateBrandCatalogImportAction @Inject constructor(
    private val brandCatalogImportService: BrandCatalogImportService,
    private val sessionDataProvider: SessionDataProvider,
    private val brandLinkScoping: BrandLinkScoping,
    private val brandLinkDefaultUserTokenResolver: BrandLinkDefaultUserTokenResolver,
    private val validatedCatalogImportRequestFactory: ValidatedCatalogImportRequest.Factory,
) : WebAction {
    /**
     * don't add code here, all the functionality should be in [handleRequest]
     */
    @Post("$API_BRAND_PATH/catalog-import/create")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @LogRequest
    fun create(
        @RequestBody request: BrandCatalogImport,
    ): BrandCatalogImport {
        return handleRequest(request, sessionDataProvider.getOrThrow().userToken!!)
    }

    /**
     * don't add code here, all the functionality should be in [handleRequest]
     */
    @Post("$SHOPIFY_SALES_CHANNEL_PATH/catalog-import/create")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    @LogRequest
    fun createForShopifySalesChannel(
        @RequestBody request: BrandCatalogImport,
    ): BrandCatalogImport {
        return handleRequest(request, brandLinkDefaultUserTokenResolver.resolveOrThrow(brandLinkScoping.brandLinkId))
    }

    @VisibleForTesting
    internal fun handleRequest(request: BrandCatalogImport, userToken: Token<USER>): BrandCatalogImport {
        val validatedCatalogImportRequest = validatedCatalogImportRequestFactory.fromRequest(request)
        return brandCatalogImportService.createCatalogImport(validatedCatalogImportRequest, userToken)
    }
}
