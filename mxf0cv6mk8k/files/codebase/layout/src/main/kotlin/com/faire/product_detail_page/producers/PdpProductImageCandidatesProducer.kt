package com.faire.product_detail_page.producers

import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.enrichment.products.producers.ProductImageCandidateSet
import com.faire.enrichment.products.producers.ProductImageCandidateSetBuilder
import com.faire.enrichment.products.producers.ProductImageCandidateSetBuilder.ProductImageInputs
import com.faire.images.selectProductPrimaryImage
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_listing_quality.decision.ProductContentDecisionSurfaces
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Builds the graph-agnostic [ProductImageCandidateSet] for the PDP product graph from [Product]
 * images so [com.faire.enrichment.products.producers.ProductContentDecisionProducer] and
 * [PdpBanditMergedProductContentSuggestionsProducer] stay surface-neutral. Maps [Product] to the
 * neutral inputs consumed by [ProductImageCandidateSetBuilder], matching layout and search adapters.
 */
@Singleton
internal class PdpProductImageCandidatesProducer @Inject constructor() : Producer {
    @Produces
    fun produces(product: Product): ProductImageCandidateSet {
        val productToken = product.token?.toToken<PRODUCT>()
            ?: return ProductImageCandidateSet(
                candidates = listOf(),
                imagesByProductToken = mapOf(),
                surface = ProductContentDecisionSurfaces.PRODUCT_DETAILS,
            )

        return ProductImageCandidateSetBuilder.build(
            inputs = listOf(
                ProductImageInputs(
                    productToken = productToken,
                    baselineImage = product.selectProductPrimaryImage(),
                    images = product.images,
                    impressionId = null,
                ),
            ),
            surface = ProductContentDecisionSurfaces.PRODUCT_DETAILS,
        )
    }
}
