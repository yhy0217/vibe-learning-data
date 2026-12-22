package com.faire.shop_integration.link.brand

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.HttpUrl

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class ShopifySalesChannelReauthorizeOAuthUrlService @Inject constructor(
    private val transactor: Transactor,
    private val brandLinkScoping: BrandLinkScoping,
    private val shopifyBrandOAuthService: ShopifyBrandOAuthService,
) {
    fun getOAuthUrl(): HttpUrl {
        val shopifyStoreId = transactor.callPrimaryReadOnly { session ->
            val merchantId = PosLinkQueries.findByToken(
                session,
                brandLinkScoping.posLinkToken,
                excludeUnlinked = true,
            ).merchantId
            ShopifyStoreId.fromMerchantId(merchantId!!)
        }
        return shopifyBrandOAuthService.getShopifySalesChannelOAuthUrl(shopifyStoreId)
    }
}
