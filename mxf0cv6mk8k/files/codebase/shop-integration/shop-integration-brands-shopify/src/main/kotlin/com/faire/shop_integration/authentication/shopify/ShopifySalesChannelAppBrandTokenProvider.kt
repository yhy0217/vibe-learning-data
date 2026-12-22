package com.faire.shop_integration.authentication.shopify

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.inject.ActionScopedOptional
import com.faire.persistence.Transactor
import com.faire.shop_integration.authentication.shopify.impersonation.ImpersonationContextHolder
import com.faire.shop_integration.home_resource.ShopifyImpersonationStoreIdResolver
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.shopify_sales_channel.ShopifySalesChannelPosLinkFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.UnauthenticatedException

@Singleton
internal class ShopifySalesChannelAppBrandTokenProvider @Inject internal constructor(
    private val transactor: Transactor,
    private val shopifyJwtAuthenticator: ShopifyJwtAuthenticator,
    private val shopifySalesChannelPosLinkFetcher: ShopifySalesChannelPosLinkFetcher,
    private val impersonationContextHolder: ActionScopedOptional<ImpersonationContextHolder>,
    private val shopifyImpersonationStoreIdResolver: ShopifyImpersonationStoreIdResolver,
) {
    fun get(): Token<BRAND> {
        val impersonationContext = impersonationContextHolder.getIfInScope()?.value
        if (impersonationContext != null) {
            // Scoped to the link the token names, so a brand holding several active links stays impersonable while a
            // token naming a link that is inactive, foreign, or absent-and-ambiguous resolves to nothing and is denied.
            val resolvedStore = shopifyImpersonationStoreIdResolver.resolve(
                brandToken = impersonationContext.brandToken,
                posLinkId = impersonationContext.posLinkId,
            )
            if (resolvedStore == null) {
                throw UnauthenticatedException()
            }

            return impersonationContext.brandToken
        }

        val shopifyStoreId = shopifyJwtAuthenticator.getShopifyStoreIdForSalesChannelApp()

        return transactor.callPrimaryReadOnly { session ->
            // TODO(Ziqi): Look up integration pos link only after Shopify review
            // Look up if the Shopify store has installed the App.
            val posLinkId = shopifySalesChannelPosLinkFetcher.getPosLinkId(session, shopifyStoreId)
                ?: throw UnauthenticatedException()

            // Look up which Faire brand is actively connected to the App.
            BrandLinkQueries.findActiveBrandTokenByPosLinkId(session, posLinkId)
                ?: throw UnauthenticatedException()
        }
    }
}
