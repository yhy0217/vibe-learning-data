package com.faire.search.filters.brands

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.inference.features.NonFeatureTypes
import com.faire.inference.features.StreamingFeatureStore
import com.faire.search.brands.BrandsInActiveCartFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutBrandsInActiveCartFetcher @Inject constructor(
    private val streamingFeatureStore: StreamingFeatureStore,
) : BrandsInActiveCartFetcher {
    override fun getBrandTokens(
        retailerToken: Token<RETAILER>,
    ): Set<Token<BRAND>> {
        return streamingFeatureStore.getNonFeature(
            nonFeatureType = NonFeatureTypes.CartedProducts,
            identifier = retailerToken.id,
        )?.cartedProducts
            ?.asSequence()
            ?.map { cartedProduct -> cartedProduct.product }
            ?.filter { product -> !product.isCheckedOut }
            ?.mapNotNull { product -> product.brandToken }
            ?.map { brandToken -> brandToken.toToken<BRAND>() }
            ?.toSet()
            ?: setOf()
    }
}
