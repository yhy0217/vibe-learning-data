package com.faire.product_based_collections.product_listing_quality

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.enrichment.products.producers.ProductImageCandidateSet
import com.faire.enrichment.products.producers.ProductImageCandidateSetBuilder
import com.faire.enrichment.products.producers.ProductImageCandidateSetBuilder.ProductImageInputs
import com.faire.product_listing_quality.decision.ProductContentDecisionSurfaces
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.Product

internal object ProductBasedCollectionProductImageCandidatesBuilder {
    fun build(
        products: Collection<Product>,
        tilesByProductToken: Map<Token<PRODUCT>, LeanProductTile>,
    ): ProductImageCandidateSet {
        return ProductImageCandidateSetBuilder.build(
            inputs = products.mapNotNull { product ->
                val productToken = product.token?.toToken<PRODUCT>() ?: return@mapNotNull null
                val tile = tilesByProductToken[productToken]
                ProductImageInputs(
                    productToken = productToken,
                    baselineImage = tile?.bestImage,
                    images = product.images,
                    impressionId = null,
                    optionCount = product.options.size,
                )
            },
            surface = ProductContentDecisionSurfaces.PRODUCT_BASED_COLLECTION,
        )
    }
}
