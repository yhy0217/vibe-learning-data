package com.faire.product_detail_page.producers

import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_listing_quality.suggestion.ContentSuggestionType
import com.faire.product_listing_quality.suggestion.ListingQualitySuggestionFetcher
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Producer that fetches product content suggestions (e.g., hero image suggestions) for the PDP product graph.
 *
 * Retrieves the [ProductContentSuggestion] for a [Product] by delegating to [ListingQualitySuggestionFetcher].
 * Returns null if no retailer token is available in the session data, as suggestions are retailer-specific.
 *
 * ## Port note
 *
 * [ListingQualitySuggestionFetcher] is bound in Layout to `LayoutListingQualitySuggestionFetcher`, which resolves
 * [ContentSuggestionType.HeroImage] and `Description` from Layout's own replicas and delegates every other type to
 * the shared `DynamoDbListingQualitySuggestionFetcher`. The monolith's `BackendListingQualitySuggestionFetcher`
 * splits the work exactly the same way, so [ContentSuggestionType.All] resolves the same set of suggestions on
 * both sides rather than silently narrowing here.
 *
 * Distinct from `LayoutProductContentSuggestionsProducer`, which serves the tile surfaces: that one takes a list of
 * `RpcProduct` and asks for [ContentSuggestionType.Tile]. This is the single-product PDP node.
 */
@Singleton
internal class PdpProductContentSuggestionsProducer @Inject internal constructor(
    private val listingQualitySuggestionFetcher: ListingQualitySuggestionFetcher,
) : Producer {
    @Produces
    fun produces(
        product: Product,
        sessionData: SessionData,
    ): ProductContentSuggestion? {
        // Even though we no longer use the retailer token to filter suggestions *here*, we'll do so eventually.
        // So if the token is null (e.g. logged out / brand preview), we won't need the suggestions.
        if (sessionData.retailerToken == null) return null
        val productToken = product.token!!.toToken<PRODUCT>()
        return listingQualitySuggestionFetcher.getSuggestions(
            listOf(productToken),
            ContentSuggestionType.All,
        )[productToken]
    }
}
