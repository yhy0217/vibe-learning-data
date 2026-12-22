package com.faire.product.producers

import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_listing_quality.suggestion.ContentSuggestionType
import com.faire.product_listing_quality.suggestion.ListingQualitySuggestionFetcher
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductContentSuggestionProducer @Inject internal constructor(
    private val listingQualitySuggestionFetcher: ListingQualitySuggestionFetcher,
) : Producer {
    @Produces
    fun produces(cartProducts: Map<Token<PRODUCT>, CartProductForCartRetrieval>): Map<Token<PRODUCT>, ProductContentSuggestion> {
        val productTokens = cartProducts.keys.toList()
        return listingQualitySuggestionFetcher.getSuggestions(
            productTokens = productTokens,
            suggestionTypes = ContentSuggestionType.Tile,
        )
    }
}
