package com.faire.search_suggestions.producers.typeahead

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.layout.persistence.DbBrand.Companion.getBrandsByTokens
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.layout.LayoutBrand
import com.faire.search.SearchBrandSuggestionsClient
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

private const val MAX_DISPLAY_BRANDS = 5

internal data class TypeaheadBrandSuggestions(
    val displayBrands: Map<Token<BRAND>, LayoutBrand>,
    val retrievedBrands: Map<Token<BRAND>, LayoutBrand>,
)

/**
 * Producer that fetches brand suggestions and their data for typeahead.
 * This runs in parallel with recent searches and query suggestion fetching.
 */
@Singleton
internal class TypeaheadBrandSuggestionsProducer @Inject constructor(
    private val searchBrandSuggestionsClient: SearchBrandSuggestionsClient,
    private val wireCache: WireCache,
) : Producer {
    @Produces
    fun produce(query: String): TypeaheadBrandSuggestions {
        val brandTokenStrings =
            searchBrandSuggestionsClient.fetchBrandSuggestions(query, skipImpressionRecording = true)
        val displayBrandTokens = brandTokenStrings.take(MAX_DISPLAY_BRANDS).mapNotNull(::toBrandTokenOrNull)
        val retrievedBrandTokens = brandTokenStrings.mapNotNull(::toBrandTokenOrNull)

        if (retrievedBrandTokens.isEmpty()) {
            return TypeaheadBrandSuggestions(displayBrands = mapOf(), retrievedBrands = mapOf())
        }

        val brandsByToken = wireCache.getBrandsByTokens(retrievedBrandTokens)
        return TypeaheadBrandSuggestions(
            displayBrands = displayBrandTokens.toOrderedBrandMap(brandsByToken),
            retrievedBrands = retrievedBrandTokens.toOrderedBrandMap(brandsByToken),
        )
    }

    private fun toBrandTokenOrNull(tokenString: String): Token<BRAND>? {
        return runCatching { tokenString.toToken<BRAND>() }.getOrNull()
    }

    private fun List<Token<BRAND>>.toOrderedBrandMap(
        brandsByToken: Map<Token<BRAND>, LayoutBrand>,
    ): Map<Token<BRAND>, LayoutBrand> {
        return mapNotNull { token -> brandsByToken[token]?.let { token to it } }.toMap()
    }
}

@Singleton
internal class TypeaheadDisplayBrandSuggestionsProducer @Inject constructor() : Producer {
    @Produces
    fun produce(
        brandSuggestions: TypeaheadBrandSuggestions,
    ): Map<Token<BRAND>, LayoutBrand> {
        return brandSuggestions.displayBrands
    }
}

/**
 * The brands whose metadata is worth fetching: the whole retrieved pool, because heterogeneous
 * selection lets any of them win a slot. Separate from the display set, which drives what renders and
 * must stay capped. Both metadata fetchers are batched loading caches, so widening the token set costs
 * a larger MGET and a larger IN clause rather than more round trips.
 */
@Singleton
internal class TypeaheadMetadataBrandSuggestionsProducer @Inject constructor() : Producer {
    @Produces
    @TypeaheadMetadataBrands
    fun produce(
        brandSuggestions: TypeaheadBrandSuggestions,
    ): Map<Token<BRAND>, LayoutBrand> {
        return brandSuggestions.retrievedBrands
    }
}

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FUNCTION)
internal annotation class TypeaheadMetadataBrands
