package com.faire.layout.product_listing_quality.suggestion

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.ListingQualityHeroImageSuggestionQueries
import com.faire.layout.persistence.ListingQualityRecommendationQueries
import com.faire.layout.persistence.ProductOptionQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionType
import com.faire.product_listing_quality.suggestion.ContentSuggestionType
import com.faire.product_listing_quality.suggestion.DynamoDbListingQualitySuggestionFetcher
import com.faire.product_listing_quality.suggestion.ListingQualitySuggestionFetcher
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.DescriptionRecommendation
import jakarta.inject.Inject

private val logger = Logger.getLogger(ProductArea.PRODUCT_LISTING_QUALITY)

/**
 * Implementation of [ListingQualitySuggestionFetcher] that retrieves suggestions from the layout database.
 *
 * This class uses a [Transactor] to perform read-only database operations.
 */
class LayoutListingQualitySuggestionFetcher @Inject internal constructor(
    private val transactor: Transactor,
    private val dynamoSuggestionFetcher: DynamoDbListingQualitySuggestionFetcher,
) : ListingQualitySuggestionFetcher {
    override fun getSuggestions(
        productTokens: List<Token<PRODUCT>>,
        suggestionTypes: Set<ContentSuggestionType>,
    ): Map<Token<PRODUCT>, ProductContentSuggestion> = dynamoSuggestionFetcher.getAndMergeSuggestions(
        productTokens = productTokens,
        suggestionTypes = suggestionTypes,
        existingSuggestions = loadSuggestionsFromDb(productTokens, suggestionTypes),
    )

    private fun loadSuggestionsFromDb(
        productTokens: List<Token<PRODUCT>>,
        suggestionTypes: Set<ContentSuggestionType>,
    ): Map<Token<PRODUCT>, ProductContentSuggestion> {
        val shouldFetchHeroImages = ContentSuggestionType.HeroImage in suggestionTypes
        val shouldFetchDescriptions = ContentSuggestionType.Description in suggestionTypes
        if (!shouldFetchHeroImages && !shouldFetchDescriptions) {
            return mapOf()
        }

        val productTokensSet = productTokens.toSet()

        return transactor.callReplicaReadOnly { session ->
            // Bulk load a Map of Product token -> Suggested Hero Image
            val productToImageSuggestions = if (shouldFetchHeroImages) {
                loadImageSuggestions(session, productTokens)
            } else {
                mapOf()
            }
            val descriptionSuggestions = if (shouldFetchDescriptions) {
                loadDescriptionSuggestions(session, productTokensSet)
            } else {
                mapOf()
            }

            // Bulk load a Map of Product token -> ProductOption count (only for products with hero image selection suggestion)
            val productsWithHis = productToImageSuggestions.filter { it.value.hisModelVersion != null }.keys
            val productOptionCounts = if (productsWithHis.isEmpty()) {
                mapOf()
            } else {
                ProductOptionQueries.getProductOptionCountByProductToken(session, productsWithHis)
            }

            val tokens = if (productToImageSuggestions.isNotEmpty()) productTokensSet else descriptionSuggestions.keys

            tokens.associateWith { token ->
                ProductContentSuggestion(
                    productToken = token,
                    heroImage = productToImageSuggestions[token],
                    supplement = ProductContentSuggestion.Supplement(
                        optionCount = productOptionCounts[token]?.toInt(),
                    ),
                    description = descriptionSuggestions[token],
                )
            }
        }
    }

    private fun loadDescriptionSuggestions(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, ProductContentSuggestion.ProductDescription> {
        return ListingQualityRecommendationQueries
            .findDescriptionFormattingRecommendationsByProductTokens(session, productTokens)
            .mapValues { (_, text) ->
                ProductContentSuggestion.ProductDescription(
                    text = text,
                    modelVersion = DescriptionRecommendation.ModelVersion.DESCRIPTION_FORMATTING_V1,
                )
            }
    }

    private fun loadImageSuggestions(
        session: ReadSession,
        productTokens: List<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, ProductContentSuggestion.HeroImageSuggestion> {
        val suggestions = ListingQualityHeroImageSuggestionQueries
            .getActiveSuggestionsByProductTokens(session, productTokens)
            .groupBy { it.productToken }

        return suggestions.mapNotNull { (productToken, activeSuggestions) ->
            val hisSuggestions = activeSuggestions.filter { it.type == ListingQualityHeroImageSuggestionType.SWAP }
            val focusSuggestions = activeSuggestions.filter { it.type == ListingQualityHeroImageSuggestionType.CROP }
            if (hisSuggestions.size > 1 || focusSuggestions.size > 1) {
                logger.error("Multiple active suggestions found for product $productToken")
            }
            val hisSuggestion = hisSuggestions.firstOrNull()
            val focusSuggestion = focusSuggestions.firstOrNull()
            if (hisSuggestion?.suggestedImage != null || focusSuggestion?.suggestedImage != null) {
                productToken to ProductContentSuggestion.HeroImageSuggestion(
                    image = hisSuggestion?.suggestedImage?.toWire(),
                    focusImage = focusSuggestion?.suggestedImage?.toWire(),
                    hisModelVersion = hisSuggestion?.modelVersion,
                    focusModelVersion = focusSuggestion?.modelVersion,
                )
            } else {
                null
            }
        }.toMap()
    }
}
