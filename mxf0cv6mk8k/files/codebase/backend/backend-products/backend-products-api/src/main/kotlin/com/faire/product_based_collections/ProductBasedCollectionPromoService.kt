package com.faire.product_based_collections

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.persistence.ReadSession

/**
 * A public service for product based collection promotions
 * This allows external modules to look up product based collection related promotions
 */
interface ProductBasedCollectionPromoService {
    fun getProductBasedCollectionBpcTokens(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): Set<Token<BRAND_PROMO_COLLECTION>>

    fun getProductBasedCollectionNames(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productBasedCollectionTokensByBrandPromoCollection: Map<Token<BRAND_PROMO_COLLECTION>, Token<PRODUCT_BASED_COLLECTION>?>,
    ): Map<Token<BRAND_PROMO_COLLECTION>, String>
}
