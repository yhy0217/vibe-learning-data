package com.faire.shop_integration.shopify_sales_channel

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.GetTemporaryPosLinkKeyResponse
import com.faire.shop_integration.authentication.shopify.ShopifyJwtAuthenticator
import com.faire.shop_integration.link.brand.TemporaryPosLinkKeyCache
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Unauthenticated
import misk.web.Get
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.jetbrains.annotations.VisibleForTesting

/**
 * Generates a temporary pos link key to be used for linking a brand application to the Shopify account.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class GetTemporaryPosLinkKeyAction @Inject constructor(
    private val shopifyJwtAuthenticator: ShopifyJwtAuthenticator,
    private val temporaryPosLinkKeyCache: TemporaryPosLinkKeyCache,
    private val shopifySalesChannelPosLinkFetcher: ShopifySalesChannelPosLinkFetcher,
) : WebAction {

    @Get("$SHOPIFY_SALES_CHANNEL_PATH/temporary-pos-link-key")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Unauthenticated
    fun getTemporaryPosLinkKey(): GetTemporaryPosLinkKeyResponse {
        val shopifyStoreId = shopifyJwtAuthenticator.getShopifyStoreIdForSalesChannelApp()

        return GetTemporaryPosLinkKeyResponse(generateTemporaryPosLinkKey(shopifyStoreId))
    }

    @VisibleForTesting
    internal fun generateTemporaryPosLinkKey(shopifyStoreId: ShopifyStoreId): String {
        val posLinkToken = shopifySalesChannelPosLinkFetcher.getLinkingPosLinkToken(shopifyStoreId)
        return temporaryPosLinkKeyCache.generateTemporaryPosLinkKey(posLinkToken)
    }
}
