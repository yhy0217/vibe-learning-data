package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireCache
import com.faire.core.jobqueue.JobPublisher
import com.faire.layout.persistence.DbProduct.Companion.getProductsByTokens
import com.faire.layout.product.ProductOptionsWireCacheHealJob
import com.faire.layout_compiler.product_tiles.ProvidedLayoutEntities
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.LayoutProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class LayoutWireProductProducer @Inject internal constructor(
    private val jobPublisher: JobPublisher,
    private val wireCache: WireCache,
) : Producer {

    @Produces
    fun produces(
        productTokens: Set<Token<PRODUCT>>,
        providedLayoutEntities: ProvidedLayoutEntities?,
    ): List<LayoutProduct> {
        if (providedLayoutEntities != null) return providedLayoutEntities.products

        val productsByToken = wireCache.getProductsByTokens(productTokens)
        queueProductsWithEmptyOptions(productsByToken)
        return productsByToken.values.toList()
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
