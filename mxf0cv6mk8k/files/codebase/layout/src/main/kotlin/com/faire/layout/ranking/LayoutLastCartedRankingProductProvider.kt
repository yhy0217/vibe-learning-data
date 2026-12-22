package com.faire.layout.ranking

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.inference.features.NonFeatureTypes
import com.faire.inference.features.StreamingFeatureStore
import com.faire.layout.LayoutEntitiesProvider
import com.faire.product.ProductPriceProvider
import com.faire.ranking.RankingProduct
import com.faire.search.ranking.LastCartedRankingProductProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Layout-side implementation of [LastCartedRankingProductProvider]. Mirrors
 * [LayoutLastClickedRankingProductProvider] but reads from the
 * [NonFeatureTypes.CartedProducts] stream.
 */
@Singleton
class LayoutLastCartedRankingProductProvider @Inject internal constructor(
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val streamingFeatureStore: StreamingFeatureStore,
    private val productPriceProvider: ProductPriceProvider,
) : LastCartedRankingProductProvider {
    override fun getForRetailer(retailerToken: Token<RETAILER>): RankingProduct? {
        val lastCartedProductToken = streamingFeatureStore.getNonFeature(
            nonFeatureType = NonFeatureTypes.CartedProducts,
            identifier = retailerToken.id,
        )?.cartedProducts
            ?.firstOrNull()
            ?.product
            ?.productToken
            ?.toToken<PRODUCT>()
        return lastCartedProductToken?.let { productToken ->
            layoutEntitiesProvider.getLayoutProductsByToken(listOf(productToken))[productToken]
                ?.let { RankingProduct.fromLayoutProduct(it, productPriceProvider) }
        }
    }
}
