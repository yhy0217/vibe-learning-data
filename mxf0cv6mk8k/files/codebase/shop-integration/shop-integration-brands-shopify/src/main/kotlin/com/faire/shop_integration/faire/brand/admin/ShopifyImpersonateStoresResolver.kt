package com.faire.shop_integration.faire.brand.admin

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.shop_integration.ShopifyImpersonateStore
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.PosLinkLifecycleManager.Companion.SETTINGS_STATES
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal fun interface ShopifyImpersonateStoresResolver {
    fun resolve(brandToken: Token<BRAND>): List<ShopifyImpersonateStore>
}

@Singleton
internal class RealShopifyImpersonateStoresResolver @Inject constructor(
    private val linkScoping: BrandLinkScoping,
    private val transactor: Transactor,
) : ShopifyImpersonateStoresResolver {
    override fun resolve(brandToken: Token<BRAND>): List<ShopifyImpersonateStore> {
        return linkScoping.inFaireBrandScope(brandToken, useReplica = true) {
            transactor.callReplicaReadOnly { session ->
                BrandLinkQueries.findAllActiveByBrandToken(session, brandToken)
                    .asSequence()
                    .map { it.pos_link }
                    .filter { it.posSource == SHOPIFY_SALES_CHANNEL_BRAND && it.linkState in SETTINGS_STATES }
                    .mapNotNull { posLink ->
                        val merchantId = posLink.merchantId ?: return@mapNotNull null
                        ShopifyImpersonateStore(
                            storeUrl = ShopifyStoreId.fromMerchantId(merchantId).shopUrl,
                            posLinkId = posLink.token.id,
                            state = posLink.linkState,
                        )
                    }
                    .sortedBy { it.storeUrl }
                    .toList()
            }
        }
    }
}
