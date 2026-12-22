package com.faire.layout_compiler.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.jobqueue.JobPublisher
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.product.ProductOptionsWireCacheHealJob
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.LayoutProduct
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val BATCHED_PRODUCT_TOKENS_COUNT = 30

@Singleton
internal class WireProductsProducer @Inject constructor(
    private val jobPublisher: JobPublisher,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
) : Producer {
    @Produces
    fun produces(
        @Batched(BATCHED_PRODUCT_TOKENS_COUNT)
        productTokens: List<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, Pair<LayoutProduct, LayoutBrand>> {
        val productsByToken = layoutEntitiesProvider.getLayoutProductsByToken(productTokens)
        queueProductsWithEmptyOptions(productsByToken)
        val brandsByToken = layoutEntitiesProvider.getLayoutBrandsByToken(
            brandTokens = productsByToken
                .values.map { it.brandToken!!.toToken() },
        )

        return productsByToken.mapValues { (_, product) ->
            product to brandsByToken.getValue(product.brandToken!!.toToken())
        }
    }

    private fun queueProductsWithEmptyOptions(productsByToken: Map<Token<PRODUCT>, LayoutProduct>) {
        val jobsToPublish = productsByToken.asSequence()
            .filter { (_, product) -> product.options.isEmpty() }
            .map { (productToken, _) -> ProductOptionsWireCacheHealJob(productToken = productToken.id) }
            .toList()

        if (jobsToPublish.isNotEmpty()) {
            jobPublisher.publishInBatch(jobsToPublish)
        }
    }
}
