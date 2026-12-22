package com.faire.shop_integration.home_resource

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.PosIntegrationSource
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.PosLinkLifecycleManager.Companion.SETTINGS_STATES
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal fun interface ShopifyImpersonationStoreIdResolver {
    /** Returns null rather than guessing when the destination is ambiguous, so callers fail closed. */
    fun resolve(brandToken: Token<BRAND>, posLinkId: String?): ShopifyStoreId?
}

@Singleton
internal class TransactorShopifyImpersonationStoreIdResolver @Inject constructor(
    private val transactor: Transactor,
) : ShopifyImpersonationStoreIdResolver {
    override fun resolve(brandToken: Token<BRAND>, posLinkId: String?): ShopifyStoreId? {
        val pinnedPosLinkId = posLinkId?.takeIf { it.isNotBlank() }

        return transactor.callPrimaryReadOnly { session ->
            val activeBrandLinks = BrandLinkQueries.findAllActiveByBrandToken(session, brandToken)
            val brandLink = if (pinnedPosLinkId == null) {
                activeBrandLinks.singleOrNull()
            } else {
                activeBrandLinks.singleOrNull { it.pos_link.token.id == pinnedPosLinkId }
            } ?: return@callPrimaryReadOnly null

            val posLink = brandLink.pos_link
            val merchantId = posLink.merchantId
            if (posLink.posSource != PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND ||
                posLink.linkState !in SETTINGS_STATES ||
                merchantId == null
            ) {
                return@callPrimaryReadOnly null
            }
            ShopifyStoreId.fromMerchantId(merchantId)
        }
    }
}
