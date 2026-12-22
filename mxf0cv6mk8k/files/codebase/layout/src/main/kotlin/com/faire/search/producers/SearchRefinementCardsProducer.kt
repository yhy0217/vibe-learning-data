package com.faire.search.producers

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.cache.WireCache
import com.faire.layout.persistence.DbProduct.Companion.getProductsByTokens
import com.faire.layout.selectProductPrimaryImage
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.RefinementKind
import com.faire.search.SearchRefinementShownCounter
import com.faire.search.SearchRefinementShownCounter.Labels.PLACEMENT
import com.faire.search.SearchRefinementShownCounter.Labels.STAGE
import com.faire.search.SearchRefinementShownCounter.Stage.DEDUPLICATED
import com.faire.search.SearchRefinementShownCounter.Stage.NO_PRODUCTS
import com.faire.search.SearchRefinementShownCounter.Stage.SUCCESS
import com.faire.search.producers.SearchRefinementCardProductsProducer.RefinementCardWithProducts
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class SearchRefinementCardsProducer @Inject constructor(
    private val wireCache: WireCache,
) : Producer {

    companion object {
        const val MAX_REFINEMENT_CANDIDATES = 5
        const val MIN_REFINEMENT_CARDS = 3
    }

    @Produces
    fun produces(
        refinementCardsWithProducts: List<RefinementCardWithProducts>,
    ): RefinementCardsByPlacement {
        val allProductTokens = refinementCardsWithProducts.flatMap { it.products }.distinct()
        val productsByToken = if (allProductTokens.isEmpty()) {
            mapOf()
        } else {
            wireCache.getProductsByTokens(allProductTokens)
        }

        return RefinementCardsByPlacement(
            refinementCardsWithProducts.groupBy { it.placement }.mapValues { (placement, cards) ->
                buildCards(
                    placement = placement,
                    cardsWithProducts = cards,
                    productsByToken = productsByToken,
                )
            },
        )
    }

    private fun buildCards(
        placement: RefinementCardPlacement,
        cardsWithProducts: List<RefinementCardWithProducts>,
        productsByToken: Map<Token<TokenType.PRODUCT>, LayoutProduct>,
    ): List<RefinementCard> {
        val cardsWithNonEmptyProducts = cardsWithProducts.filter { it.products.isNotEmpty() }
        if (cardsWithNonEmptyProducts.size < MIN_REFINEMENT_CARDS) {
            SearchRefinementShownCounter.increment(STAGE withValue NO_PRODUCTS, PLACEMENT withValue placement)
            return listOf()
        }

        val usedProductTokens = mutableSetOf<Token<TokenType.PRODUCT>>()

        val result = cardsWithNonEmptyProducts.mapNotNull { card ->
            val (productToken, image) = card.products
                .asSequence()
                .filter { it !in usedProductTokens }
                .firstNotNullOfOrNull { token ->
                    productsByToken[token]?.selectProductPrimaryImage()?.let { img -> token to img }
                } ?: return@mapNotNull null

            usedProductTokens.add(productToken)

            RefinementCard(
                displayText = card.displayText,
                refinementQuery = card.refinementQuery.lowercase(),
                image = image,
                kind = card.kind,
            )
        }

        val stage = if (result.size < MIN_REFINEMENT_CARDS) DEDUPLICATED else SUCCESS
        SearchRefinementShownCounter.increment(STAGE withValue stage, PLACEMENT withValue placement)
        return if (stage == SUCCESS) result else listOf()
    }

    data class RefinementCard(
        val displayText: String,
        val refinementQuery: String,
        val image: Image,
        val kind: RefinementKind,
    )
}
