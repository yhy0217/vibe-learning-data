package com.faire.shop_integration.link.brand

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.common.OperationalDoc
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.GetShopifyBrandAppReauthorizeRedirectResponse
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.pos.shopify.ShopifySalesChannelOAuthPermissionsProvider
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.shopify.client.ShopifyClient
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import graphql.VisibleForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Authenticated
import misk.web.Get
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@OperationalDoc(
    purpose = """
        Tells the Sales Channel app whether the brand's Shopify access token has all the scopes Faire currently
        requires and, if not, returns the Shopify OAuth URL the brand must visit to grant them.
    """,
    failureImpact = """
        The Sales Channel app cannot tell whether reauthorization is needed, so the brand may not be prompted to grant
        missing scopes and features depending on them stay degraded. Read-only and safe to retry. A Shopify API
        failure while reading the current scopes surfaces as an error.
    """,
)
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class GetShopifyBrandAppReauthorizeRedirectAction @Inject constructor(
    private val brandLinkScoping: BrandLinkScoping,
    private val posLinkScoping: PosLinkScoping,
    private val shopifyClient: ShopifyClient,
    private val shopifySalesChannelOAuthPermissionsProvider: ShopifySalesChannelOAuthPermissionsProvider,
    private val shopifySalesChannelReauthorizeOAuthUrlService: ShopifySalesChannelReauthorizeOAuthUrlService,
) : WebAction {
    /**
     * Don't add code here, all the functionality should be in [handleRequest]
     */
    @Get("$SHOPIFY_SALES_CHANNEL_PATH/reauthorize")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    fun getReauthorizeRedirect(): GetShopifyBrandAppReauthorizeRedirectResponse {
        return handleRequest()
    }

    @VisibleForTesting
    fun handleRequest(): GetShopifyBrandAppReauthorizeRedirectResponse {
        val appDefaultPermissions = shopifySalesChannelOAuthPermissionsProvider.getPermissions()
        val hasAllDefaultPermissions = posLinkScoping.inTokenScopedContext(
            contextToken = brandLinkScoping.posLinkToken,
            useReplica = false,
        ) {
            val currentShopifyPermissions = shopifyClient.getAccessScopes().accessScopes.map { it.handle!! }

            currentShopifyPermissions.containsAll(appDefaultPermissions)
        }

        if (hasAllDefaultPermissions) {
            return GetShopifyBrandAppReauthorizeRedirectResponse(
                requiresReauth = false,
            )
        }

        return GetShopifyBrandAppReauthorizeRedirectResponse(
            reauthorizeRedirectUrl = shopifySalesChannelReauthorizeOAuthUrlService.getOAuthUrl().toString(),
            requiresReauth = true,
        )
    }
}
