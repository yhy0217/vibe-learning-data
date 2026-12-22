package com.faire.shop_integration.faire.brand.product_match

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.persistence.Id
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.shopify.ShopifyPosProductPersistedListener
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandShopifyPosProductPersistedListener @Inject internal constructor(
    private val brandPosProductMatchRecomputer: BrandPosProductMatchRecomputer,
) : ShopifyPosProductPersistedListener {
    override fun onPosProductPersisted(posLinkToken: Token<RETAILER_POS_LINK>, posProductId: Id<DbPosProduct>) {
        brandPosProductMatchRecomputer.recomputeMatchStatusesForPosProduct(posLinkToken, posProductId)
    }
}
