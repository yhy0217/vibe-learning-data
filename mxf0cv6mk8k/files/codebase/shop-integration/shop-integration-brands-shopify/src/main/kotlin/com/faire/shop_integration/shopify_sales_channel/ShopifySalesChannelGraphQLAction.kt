package com.faire.shop_integration.shopify_sales_channel

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.shop_integration.authentication.shopify.ShopifyJwtAuthenticator
import com.faire.shop_integration.authentication.shopify.impersonation.ShopifyImpersonatedCaller
import com.faire.shop_integration.authentication.shopify.impersonation.ShopifyImpersonatedCallerResolver
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.syncpos.common.persistence.ShopifySalesChannelPosLinkQueries
import com.faire.shop_integration.syncpos.shopify.ShopifyGraphQLProxy
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.UnauthenticatedException
import misk.security.authz.Unauthenticated
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class ShopifySalesChannelGraphQLAction @Inject constructor(
    private val shopifyJwtAuthenticator: ShopifyJwtAuthenticator,
    private val shopifyGraphQLProxy: ShopifyGraphQLProxy,
    private val impersonatedCallerResolver: ShopifyImpersonatedCallerResolver,
    private val brandLinkScoping: BrandLinkScoping,
) : WebAction {

    /**
     * Must not carry `@ShopifySalesChannelAppScoping`, even though the impersonation branch below enters brand scope
     * by hand and so looks like a candidate for it: that annotation is what installs
     * `ShopifyImpersonationWriteGateInterceptor`, which reads this `@Post` as a mutation and would 403 every
     * read-only impersonated query. `ScopedWriteActionCoverageTest` cannot catch the mistake because this route is
     * `@Unauthenticated`. What keeps the route read-only for every caller is [shopifyGraphQLProxy]`.proxyQuery`, which
     * applies `ShopifyGraphQLMutationGuard.requireQueryOnly`.
     */
    @Post("$SHOPIFY_SALES_CHANNEL_PATH/graphql")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @RequestContentType(MediaTypes.TEXT_PLAIN_UTF8)
    @ResponseContentType(MediaTypes.TEXT_PLAIN_UTF8)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Unauthenticated
    @DoNotLogRequest
    fun salesChannelGraphQL(
        @RequestBody request: String,
    ): String {
        // The Shopify verify runs first and unchanged: the signing key decides which kind of token this is, never a
        // claim, so a brand's own session can never fall through to the impersonation branch.
        val shopifyStoreId = try {
            shopifyJwtAuthenticator.getShopifyStoreIdForSalesChannelApp()
        } catch (e: UnauthenticatedException) {
            val impersonatedCaller = impersonatedCallerResolver.resolve() ?: throw e
            return impersonatedSalesChannelGraphQL(impersonatedCaller, request)
        }

        return shopifyGraphQLProxy.proxyQuery(
            shopifyStoreId = shopifyStoreId,
            request = request,
            posLinkFetcher = { session -> ShopifySalesChannelPosLinkQueries.findActivePosLink(session, shopifyStoreId) },
        )
    }

    private fun impersonatedSalesChannelGraphQL(
        impersonatedCaller: ShopifyImpersonatedCaller,
        request: String,
    ): String {
        val shopifyStoreId = impersonatedCaller.shopifyStoreId
        val posLinkFetcher = { session: ReadSession ->
            ShopifySalesChannelPosLinkQueries.findActivePosLink(session, shopifyStoreId)
        }

        return brandLinkScoping.inFaireBrandScope(impersonatedCaller.brandToken, useReplica = false) {
            shopifyGraphQLProxy.proxyQuery(
                shopifyStoreId = shopifyStoreId,
                request = request,
                posLinkFetcher = posLinkFetcher,
            )
        }
    }
}
