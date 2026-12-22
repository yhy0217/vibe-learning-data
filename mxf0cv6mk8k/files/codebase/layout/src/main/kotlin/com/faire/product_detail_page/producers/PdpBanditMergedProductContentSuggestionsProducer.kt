package com.faire.product_detail_page.producers

import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.enrichment.products.producers.HeroImageBanditSuggestionMerger
import com.faire.enrichment.products.producers.ProductImageCandidateSet
import com.faire.enrichment.products.producers.RawListingQualitySuggestions
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_listing_quality.decision.ProductContentDecisionResponse
import com.faire.product_listing_quality.decision.ProductContentDecisionXpArm
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Merges hero-image bandit decisions into the PDP's raw [ProductContentSuggestion] so
 * [PdpApplicableProductContentSuggestionsProducer] can treat the chosen image as a standard
 * HIS_BANDIT_V2 suggestion before suggestion applicability.
 *
 * [ProductContentDecisionResponse] comes from
 * [com.faire.enrichment.products.producers.ProductContentDecisionProducer], which already lives in
 * `core-enrichment` and needs only [ProductImageCandidateSet] and the session — so Layout registers
 * that shared node at graph-assembly time rather than porting a copy of it.
 */
@Singleton
internal class PdpBanditMergedProductContentSuggestionsProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        product: Product,
        @RawListingQualitySuggestions rawSuggestion: ProductContentSuggestion?,
        productImageCandidateSet: ProductImageCandidateSet,
        productContentDecisionResponse: ProductContentDecisionResponse,
    ): ProductContentSuggestion? {
        if (productContentDecisionResponse.xpArm != ProductContentDecisionXpArm.TREATMENT) {
            return rawSuggestion
        }
        val productToken = product.token?.toToken<PRODUCT>() ?: return rawSuggestion
        val suggestions = listOfNotNull(rawSuggestion).associateBy { it.productToken }
        val merged = HeroImageBanditSuggestionMerger.merge(
            suggestions = suggestions,
            imageDecisions = productContentDecisionResponse.imageResponse.decisions,
            chosenImagesByProduct = productImageCandidateSet.imagesByProductToken,
            originalImageTokensByProduct = productImageCandidateSet.originalImageTokensByProductToken,
        )
        return merged[productToken] ?: rawSuggestion
    }
}
