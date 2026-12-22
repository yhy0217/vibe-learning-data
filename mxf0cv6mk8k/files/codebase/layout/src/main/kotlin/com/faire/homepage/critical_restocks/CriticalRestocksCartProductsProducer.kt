package com.faire.homepage.critical_restocks

import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.inference.features.NonFeatureTypes
import com.faire.inference.features.StreamingFeatureStore
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksCartProductsProducer @Inject constructor(
    private val streamingFeatureStore: StreamingFeatureStore,
) : Producer {
    override val timeout: Duration = Duration.ofMillis(30)

    @Produces
    fun produces(dueScoreGate: Result<CriticalRestocksDueScoreGateResult>): CriticalRestocksCartProducts {
        val scored = dueScoreGate.getOrNull()
        if (scored !is CriticalRestocksDueScoreGateResult.Passed) return CriticalRestocksCartProducts.NONE
        val cartedProducts = streamingFeatureStore.getNonFeature(
            nonFeatureType = NonFeatureTypes.CartedProducts,
            identifier = scored.request.retailerToken.id,
        )?.cartedProducts.orEmpty()
        val productTokensInCart = cartedProducts
            .map { it.product }
            .filter { !it.isCheckedOut && (it.quantity ?: 1L) > 0L }
            .mapToSet { it.productToken.toToken<PRODUCT>() }
        return CriticalRestocksCartProducts(productTokensInCart)
    }
}
