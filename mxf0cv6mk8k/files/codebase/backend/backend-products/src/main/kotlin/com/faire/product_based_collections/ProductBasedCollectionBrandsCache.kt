package com.faire.product_based_collections

import com.faire.api.ApiException.Companion.notFound
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toJodaCurrencyUnit
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.cache.getBrandsWithTokens
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Brand
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

/**
 * Lightweight brands cache for product_based_collections that needs simple brand information
 * like shopCurrency. Uses WireCache for fast lookups.
 */
@Singleton
@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class ProductBasedCollectionBrandsCache @Inject internal constructor(
    private val wireCache: WireCache,
) {

    fun getBrandsByTokens(brandTokens: Collection<Token<BRAND>>): Map<Token<BRAND>, BrandView> {
        return wireCache.getBrandsWithTokens(brandTokens).mapValues { (_, brand) -> brand.toBrandView() }
    }

    fun getBrand(brandToken: Token<BRAND>): BrandView {
        return getBrandsByTokens(listOf(brandToken))
            .values.singleOrNull()
            ?: throw notFound(entityToken = brandToken, message = "Brand does not exist")
    }

    data class BrandView(
        val token: Token<BRAND>,
        val shopCurrency: CurrencyUnit,
    )
}

private fun Brand.toBrandView(): ProductBasedCollectionBrandsCache.BrandView {
    return ProductBasedCollectionBrandsCache.BrandView(
        token = token!!.toToken(),
        shopCurrency = shopCurrency!!.toJodaCurrencyUnit(),
    )
}
