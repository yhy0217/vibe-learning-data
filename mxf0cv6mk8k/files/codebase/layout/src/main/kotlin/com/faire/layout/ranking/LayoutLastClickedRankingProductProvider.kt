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
import com.faire.search.ranking.LastClickedRankingProductProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class LayoutLastClickedRankingProductProvider @Inject internal constructor(
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val streamingFeatureStore: StreamingFeatureStore,
    private val productPriceProvider: ProductPriceProvider,
) : LastClickedRankingProductProvider {
    override fun getForRetailer(retailerToken: Token<RETAILER>): RankingProduct? {
        val lastClickedProductToken = streamingFeatureStore.getNonFeature(
            nonFeatureType = NonFeatureTypes.ClickedProducts,
            identifier = retailerToken.id,
        )?.clickedProducts
            ?.firstOrNull()
            ?.product
            ?.productToken
            ?.toToken<PRODUCT>()
        return lastClickedProductToken?.let { productToken ->
            RankingProduct.fromLayoutProduct(layoutEntitiesProvider.getLayoutProduct(productToken), productPriceProvider)
        }
    }
}
