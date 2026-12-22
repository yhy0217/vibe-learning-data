package com.faire.brand_page_search_suggestions.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.GetBrandPageSearchSuggestionsSduiResponse
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.SearchSuggestionItem
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandPageSearchSuggestionProductsProducer @Inject constructor(
    private val itemFactory: BrandPageSearchSuggestionItemFactory,
) : Producer {
    @Produces
    fun produce(
        brandToken: Token<BRAND>,
        partitioned: BrandPageSearchSuggestions,
        response: GetBrandPageSearchSuggestionsSduiResponse,
        @Query query: String,
        @BrandPageSearchSuggestionsProducts products: Result<Map<Token<PRODUCT>, LayoutProduct>>,
        @BrandPageSearchSuggestionsCapitalizedProducts capitalizedNames: Result<Map<Token<PRODUCT>, String>>,
    ): List<SearchSuggestionItem> {
        return itemFactory.createProductItems(
            brandToken = brandToken,
            suggestions = partitioned.productSearchSuggestions,
            products = products.getOrElse { mapOf() },
            capitalizedNames = capitalizedNames.getOrElse { mapOf() },
            query = query,
            referrer = response.referrerForSearch,
        )
    }
}
