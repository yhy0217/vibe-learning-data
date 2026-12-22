package com.faire.shop_integration.shopify_sales_channel

import com.faire.BaseUrlSubdomain
import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.Subdomain
import com.faire.core.logging.LogRequest
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.shop_integration.UnlinkBrandInboundApplicationLinkResponse
import com.faire.shop_integration.authentication.shopify.ShopifyJwtAuthenticator
import com.faire.shop_integration.link.brand.BrandInboundApplicationLinkQueries
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Unauthenticated
import misk.web.Post
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.jetbrains.annotations.VisibleForTesting

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class UnlinkBrandInboundApplicationLinkAction @Inject constructor(
    private val shopifyJwtAuthenticator: ShopifyJwtAuthenticator,
    private val transactor: Transactor,
    private val shopifySalesChannelPosLinkFetcher: ShopifySalesChannelPosLinkFetcher,
) : WebAction {
    @Post("$SHOPIFY_SALES_CHANNEL_PATH/unlink-brand-inbound-application")
    @Suppress("EndpointBodyShouldExtendMessage")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Unauthenticated
    @LogRequest
    fun unlink(): UnlinkBrandInboundApplicationLinkResponse {
        val shopifyStoreId = shopifyJwtAuthenticator.getShopifyStoreIdForSalesChannelApp()

        unlinkApplicationByPosLinkToken(shopifyStoreId)

        return UnlinkBrandInboundApplicationLinkResponse()
    }

    @VisibleForTesting
    fun unlinkApplicationByPosLinkToken(shopifyStoreId: ShopifyStoreId) {
        val posLinkToken = shopifySalesChannelPosLinkFetcher.getLinkingPosLinkToken(shopifyStoreId)
        return transactor.callPrimary { session ->
            val linkedApplication = BrandInboundApplicationLinkQueries.findLinkedApplicationByPosLinkToken(
                session = session,
                posLinkToken = posLinkToken,
            ) ?: throw badRequest(
                "no brand inbound application to unlink",
            )
            linkedApplication.unlink()
            session.update(linkedApplication)
        }
    }
}
