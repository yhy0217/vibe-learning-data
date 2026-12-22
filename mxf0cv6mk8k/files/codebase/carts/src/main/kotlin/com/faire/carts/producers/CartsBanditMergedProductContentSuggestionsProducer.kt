package com.faire.carts.producers

import com.faire.carts.persistence.ProductOptionQueries
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.enrichment.products.producers.BanditProductContentSuggestionService
import com.faire.enrichment.products.producers.HeroImageBanditSuggestionMerger
import com.faire.enrichment.products.producers.ProductImageCandidateSet
import com.faire.enrichment.products.producers.RawListingQualitySuggestions
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_listing_quality.decision.ProductContentDecisionResponse
import com.faire.product_listing_quality.decision.ProductContentDecisionXpArm
import com.faire.product_listing_quality.decision.ProductImageDecision
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Cart flavour of `BanditMergedProductContentSuggestionsProducer`.
 *
 * Cart products come from a flattened blob that carries no option count, so this producer reads counts from the
 * database before merging. Reading them here rather than in [CartProductImageCandidatesProducer] scopes the query
 * to the products the bandit picked an image for, the only ones that can reach multi-option suppression.
 */
@Singleton
internal class CartsBanditMergedProductContentSuggestionsProducer @Inject constructor(
    private val banditProductContentSuggestionService: BanditProductContentSuggestionService,
    private val transactor: Transactor,
) : Producer {
    @Produces
    fun produces(
        @RawListingQualitySuggestions suggestions: Map<Token<PRODUCT>, ProductContentSuggestion>,
        productImageCandidateSet: ProductImageCandidateSet,
        productContentDecisionResponse: ProductContentDecisionResponse,
    ): Map<Token<PRODUCT>, ProductContentSuggestion> {
        if (productContentDecisionResponse.xpArm != ProductContentDecisionXpArm.TREATMENT) {
            return suggestions
        }
        val optionCounts = loadOptionCounts(
            suggestions = suggestions,
            imageDecisions = productContentDecisionResponse.imageResponse.decisions,
            originalImageTokensByProduct = productImageCandidateSet.originalImageTokensByProductToken,
        )
        return banditProductContentSuggestionService.merge(
            suggestions = suggestions,
            productImageCandidateSet = productImageCandidateSet.copy(optionCountsByProductToken = optionCounts),
            productContentDecisionResponse = productContentDecisionResponse,
        )
    }

    /** Counts are needed only for products the merger will apply a decision to and whose suggestion lacks one. */
    private fun loadOptionCounts(
        suggestions: Map<Token<PRODUCT>, ProductContentSuggestion>,
        imageDecisions: List<ProductImageDecision>,
        originalImageTokensByProduct: Map<Token<PRODUCT>, Token<IMAGE>>,
    ): Map<Token<PRODUCT>, Int> {
        val productTokens = HeroImageBanditSuggestionMerger
            .appliedDecisions(imageDecisions, originalImageTokensByProduct)
            .filter { suggestions[it.productToken]?.supplement?.optionCount == null }
            .mapToSet { it.productToken }
        if (productTokens.isEmpty()) {
            return mapOf()
        }
        return transactor.callReplicaReadOnly { session ->
            ProductOptionQueries.getProductOptionCountByProductToken(session, productTokens)
        }.mapValues { (_, count) -> count.toInt() }
    }
}
