package com.faire.shop_integration.shopify_sales_channel

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.shopify.image.ShopifyImageHashingBrandTokenProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ShopifySalesChannelImageHashingBrandTokenProvider @Inject internal constructor() :
    ShopifyImageHashingBrandTokenProvider {
    override fun getBrandTokenForImageHashing(session: ReadSession, dbPosLink: DbPosLink): Token<BRAND>? {
        return BrandLinkQueries.findActiveBrandTokenByPosLinkToken(session, dbPosLink.token)
    }
}
