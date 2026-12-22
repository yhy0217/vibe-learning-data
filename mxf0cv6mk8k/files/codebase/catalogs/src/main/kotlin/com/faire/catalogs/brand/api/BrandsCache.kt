package com.faire.catalogs.brand.api

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import org.joda.money.CurrencyUnit

/**
 * Cache for retrieving brands.
 */
interface BrandsCache {
    fun getBrandsByTokens(brandTokens: Collection<Token<BRAND>>): Map<Token<BRAND>, BrandView>

    fun getBrand(brandToken: Token<BRAND>): BrandView

    fun invalidateBrands(tokens: Iterable<Token<BRAND>>)

    /**
     * Defines a lean brand representation. This is a snapshot of the represented brand,
     * implying it is potentially out-of-date.
     */
    data class BrandView(
        val token: Token<BRAND>,
        val untranslatedName: String,
        val active: Boolean,
        val shopCurrency: CurrencyUnit,
        val ownerUserToken: Token<USER>?,
    )
}
