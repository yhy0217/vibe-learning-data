package com.faire.product_detail_page

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionsRecorder
import com.faire.product_detail_page.producers.LayoutProductPageResponseProducerGraph
import com.faire.proto.data.ProductPageResponse
import com.faire.recommendations.activity.UserInteractionLogger
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductDetailPageLayoutFetcher @Inject constructor(
    private val layoutProductPageResponseProducerGraph: LayoutProductPageResponseProducerGraph,
    private val userInteractionLogger: UserInteractionLogger,
    private val productPageInteractionLoggingResolver: ProductPageInteractionLoggingResolver,
) {
    fun fetch(productToken: Token<PRODUCT>): ProductPageResponse {
        val result = layoutProductPageResponseProducerGraph.produce(
            productToken = productToken,
            requestId = ImpressionsRecorder.generateRequestId(),
        )
        if (productPageInteractionLoggingResolver.shouldRecordInteractionInLayout()) {
            userInteractionLogger.recordProductPageInteraction(productToken.id)
        }
        return result
    }
}
