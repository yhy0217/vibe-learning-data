package com.faire.unlisted_products

import com.faire.carts.proto.AssociateUnlistedProductsRequest.BrandOrderTokenCartTokenPair
import com.faire.carts.proto.UnlistedProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.WriteSession

interface UnlistedProductsService {

    fun createOrUpdateUnlistedProducts(
        cartToken: Token<CART>,
        brandToken: Token<BRAND>,
        unlistedProducts: List<UnlistedProduct>,
    ): List<UnlistedProduct>

    fun getUnlistedProducts(
        cartToken: Token<CART>?,
        brandOrderToken: Token<BRAND_ORDER>?,
        retailerToken: Token<RETAILER>?,
    ): Map<Token<BRAND>, List<UnlistedProduct>>

    fun acceptUnlistedProducts(
        brandToken: Token<BRAND>,
        brandOrderToken: Token<BRAND_ORDER>,
        unlistedProducts: List<UnlistedProduct>,
    ): List<UnlistedProduct>

    fun rejectUnlistedProducts(
        unlistedProducts: List<UnlistedProduct>,
    ): List<UnlistedProduct>

    fun rejectUnlistedProductsByOrderToken(
        session: WriteSession,
        brandOrderToken: Token<BRAND_ORDER>,
    ): List<UnlistedProduct>

    fun associateUnlistedProducts(
        session: WriteSession,
        brandToken: Token<BRAND>,
        retailerToken: Token<RETAILER>,
        brandOrderToken: Token<BRAND_ORDER>,
    ): List<UnlistedProduct>

    fun associateUnlistedProducts(
        associations: List<BrandOrderTokenCartTokenPair>,
    )

    fun getUnlistedProductCount(
        brandOrderTokens: List<Token<BRAND_ORDER>>,
        states: List<UnlistedProduct.State>,
    ): Map<Token<BRAND_ORDER>, Long>

    companion object {
        const val MAX_BRAND_ORDER_TOKEN_FOR_COUNT = 100
        const val DEFAULT_RETAILER_PRICE_MULTIPLIER = 2
    }
}
