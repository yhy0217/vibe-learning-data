package com.faire.shop_integration.home_resource

import com.faire.BaseUrlSubdomain
import com.faire.api.ExcludeFromWebApi
import com.faire.api.Subdomain
import com.faire.core.common.OperationalDoc
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority.CRITICAL
import com.faire.shop_integration.authentication.ExternalServices
import com.faire.shop_integration.link.brand.ShopifyBrandOAuthService
import com.faire.shop_integration.pos.shopify.ShopifyApiKeyProvider
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.web.WebConstants.INTEGRATION_ROOT_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Unauthenticated
import misk.web.Get
import misk.web.QueryParam
import misk.web.Response
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import okhttp3.HttpUrl

@OperationalDoc(
    purpose = """
        Serves the embedded home page and client-side routes of the Shopify Sales Channel app for brands. Validates the
        Shopify HMAC, redirects to OAuth if the app is not installed on the shop, and otherwise renders the app shell.
    """,
    failureImpact = """
        The brand merchant sees an error instead of the Sales Channel app when opening it from the Shopify admin.
        Read-only and safe to retry by reloading. No data is written and there is no downstream impact.
    """,
)
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal class ShopifySalesChannelAppHomeResourceAction @Inject constructor(
    shopifySalesChannelAppTemplateBuilder: ShopifySalesChannelAppHomeTemplate.Builder,
) : ShopifyAppHomeResourceAction<ShopifySalesChannelAppHomeTemplate>(
    app = ExternalServices.SHOPIFY_SALES_CHANNEL_APP,
    templateBuilder = shopifySalesChannelAppTemplateBuilder,
),
    WebAction {
    @Inject
    private lateinit var shopifyBrandOAuthService: ShopifyBrandOAuthService

    @Get("$INTEGRATION_ROOT_PATH/{path:.*}")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @ResponseContentType(MediaTypes.TEXT_HTML)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @EndpointPriority(CRITICAL)
    @Unauthenticated
    @ExcludeFromWebApi
    fun handle(
        @QueryParam("hmac") hmac: String?,
        @QueryParam("shop") shopUrl: String?,
        @QueryParam("timestamp") timestamp: Long?,
        @QueryParam("locale") locale: String?,
    ): Response<Any> {
        return handleRequest(hmac = hmac, shopUrl = shopUrl, timestamp = timestamp, locale = locale)
    }

    override fun getApiKeys(): ShopifyApiKeyProvider.ApiKeys {
        return shopifyApiKeyProvider.getSalesChannelAppApiKeys()
    }

    override fun isAppInstalled(shopifyStoreId: ShopifyStoreId): Boolean {
        return shopifyBrandOAuthService.isShopifySalesChannelAppInstalled(shopifyStoreId)
    }

    override fun getAppOAuthUrl(shopifyStoreId: ShopifyStoreId): HttpUrl {
        return shopifyBrandOAuthService.getShopifySalesChannelOAuthUrl(shopifyStoreId)
    }
}
