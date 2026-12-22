package com.faire.product_listing_quality.suggestion

import com.faire.carts.persistence.ListingQualityHeroImageSuggestionQueries
import com.faire.carts.persistence.ProductOptionQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionType
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.HeroImageSuggestion
import jakarta.inject.Inject

private val logger = Logger.getLogger(ProductArea.PRODUCT_LISTING_QUALITY)

/**
 * Implementation of [ListingQualitySuggestionFetcher] that retrieves suggestions from the carts database.
 *
 * This class uses a [Transactor] to perform read-only database operations.
 */
class CartsListingQualitySuggestionFetcher @Inject internal constructor(
    private val transactor: Transactor,
    private val dynamoSuggestionFetcher: DynamoDbListingQualitySuggestionFetcher,
) : ListingQualitySuggestionFetcher {
    override fun getSuggestions(
        productTokens: List<Token<PRODUCT>>,
        suggestionTypes: Set<ContentSuggestionType>,
    ): Map<Token<PRODUCT>, ProductContentSuggestion> = dynamoSuggestionFetcher.getAndMergeSuggestions(
        productTokens = productTokens,
        suggestionTypes = suggestionTypes,
        existingSuggestions = loadImageSuggestionsFromDb(productTokens, suggestionTypes),
    )

    private fun loadImageSuggestionsFromDb(
        productTokens: List<Token<PRODUCT>>,
        suggestionTypes: Set<ContentSuggestionType>,
    ): Map<Token<PRODUCT>, ProductContentSuggestion> {
        if (ContentSuggestionType.HeroImage !in suggestionTypes) {
            return mapOf()
        }

        val productTokensSet = productTokens.toSet()

        return transactor.callReplicaReadOnly { session ->
            // Bulk load a Map of Product token -> Suggested Hero Image
            val productToImageSuggestions = loadImageSuggestions(session, productTokens)
            if (productToImageSuggestions.isEmpty()) {
                return@callReplicaReadOnly mapOf()
            }

            // Bulk load a Map of Product token -> ProductOption count (only for products with hero image selection suggestion)
            val productsWithHis = productToImageSuggestions.filter { it.value.hisModelVersion != null }.keys
            val productOptionCounts = ProductOptionQueries.getProductOptionCountByProductToken(session, productsWithHis)

            productTokensSet.map { token ->
                ProductContentSuggestion(
                    productToken = token,
                    heroImage = productToImageSuggestions[token],
                    supplement = ProductContentSuggestion.Supplement(
                        optionCount = productOptionCounts[token]?.toInt(),
                    ),
                )
            }.associateBy { it.productToken }
        }
    }

    private fun loadImageSuggestions(
        session: ReadSession,
        productTokens: List<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, HeroImageSuggestion> {
        val suggestions = ListingQualityHeroImageSuggestionQueries
            .getActiveSuggestionsByProductTokens(session, productTokens)
            .groupBy { it.productToken }

        return suggestions.mapNotNull { (key, values) ->
            val hisSuggestion = values.firstOrNull { it.type == ListingQualityHeroImageSuggestionType.SWAP }
            val focusSuggestion = values.firstOrNull { it.type == ListingQualityHeroImageSuggestionType.CROP }

            if (values.count { it.type == ListingQualityHeroImageSuggestionType.SWAP } > 1 ||
                values.count { it.type == ListingQualityHeroImageSuggestionType.CROP } > 1
            ) {
                logger.error("Multiple active suggestions found for product $key")
            }

            if (hisSuggestion?.suggestedImage != null || focusSuggestion?.suggestedImage != null) {
                key to HeroImageSuggestion(
                    image = hisSuggestion?.suggestedImage?.toImage(),
                    focusImage = focusSuggestion?.suggestedImage?.toImage(),
                    hisModelVersion = hisSuggestion?.modelVersion,
                    focusModelVersion = focusSuggestion?.modelVersion,
                )
            } else {
                null
            }
        }.toMap()
    }
}
