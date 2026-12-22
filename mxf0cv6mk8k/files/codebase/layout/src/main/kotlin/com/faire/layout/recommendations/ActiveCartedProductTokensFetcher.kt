package com.faire.layout.recommendations

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.inference.features.NonFeatureTypes
import com.faire.inference.features.StreamingFeatureStore
import com.faire.proto.inference.streaming.StreamingCartedProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val MOST_RECENTLY_CARTED_FIRST = compareByDescending<StreamingCartedProduct> { it.timestamp?.seconds ?: 0L }

@Singleton
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class ActiveCartedProductTokensFetcher @Inject internal constructor(
    private val streamingFeatureStore: StreamingFeatureStore,
) {
    fun getNonCheckedOutProductTokens(retailerToken: Token<RETAILER>): List<Token<PRODUCT>> {
        return streamingFeatureStore.getNonFeature(
            nonFeatureType = NonFeatureTypes.CartedProducts,
            identifier = retailerToken.id,
        )?.cartedProducts
            ?.asSequence()
            ?.filter { !it.product.isCheckedOut }
            ?.sortedWith(MOST_RECENTLY_CARTED_FIRST)
            ?.map { it.product.productToken.toToken<PRODUCT>() }
            ?.distinct()
            ?.toList()
            ?: listOf()
    }
}
