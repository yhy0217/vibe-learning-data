package com.faire.layout.product_listing_quality.suggestion

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_listing_quality.suggestion.ContentSuggestionType
import com.faire.product_listing_quality.suggestion.ListingQualitySuggestionFetcher
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Producer that fetches product content suggestions (e.g., hero image suggestions) for products in the Layout service.
 *
 * This producer retrieves [ProductContentSuggestion]s for a list of [ProductForEnrichment]s by delegating to
 * [ListingQualitySuggestionFetcher]. The suggestions include experimental content such as suggested hero images
 * and product option counts, which are used to enhance product displays in discovery surfaces.
 *
 * Returns an empty map if no retailer token is available in the session data, as suggestions are retailer-specific.
 */
@Singleton
internal class LayoutProductContentSuggestionsProducer @Inject internal constructor(
    private val listingQualitySuggestionFetcher: ListingQualitySuggestionFetcher,
) : Producer {
    @Produces
    fun produces(
        productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, ProductContentSuggestion> {
        return listingQualitySuggestionFetcher.getSuggestions(
            productTokens = productTokens.toList(),
            suggestionTypes = ContentSuggestionType.Tile,
        )
    }
}
