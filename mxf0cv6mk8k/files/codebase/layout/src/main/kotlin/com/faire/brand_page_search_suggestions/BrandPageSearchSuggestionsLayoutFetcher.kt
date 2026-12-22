package com.faire.brand_page_search_suggestions

import com.faire.brand_page_search_suggestions.producers.BrandPageSearchSuggestionsProducerGraph
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionsRecorder
import com.faire.proto.data.GetLayoutV3BrandPageSearchSuggestionsResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_PRODUCT_SEARCH_SUGGESTIONS)
internal class BrandPageSearchSuggestionsLayoutFetcher @Inject constructor(
    private val brandPageSearchSuggestionsProducerGraph: BrandPageSearchSuggestionsProducerGraph,
) {
    fun getSuggestions(
        brandToken: Token<BRAND>,
        query: String,
    ): GetLayoutV3BrandPageSearchSuggestionsResponse {
        val requestId = ImpressionsRecorder.generateRequestId()

        val viewLayout = brandPageSearchSuggestionsProducerGraph.produce(
            brandToken = brandToken,
            query = query,
            requestId = requestId,
        )

        val hasItems = viewLayout.content
            .asSequence()
            .mapNotNull { it.layoutSection }
            .flatMap { it.components.asSequence() }
            .mapNotNull { it.searchSuggestionsComponent }
            .any { it.items.isNotEmpty() }

        if (!hasItems) {
            return GetLayoutV3BrandPageSearchSuggestionsResponse(requestId = requestId)
        }

        return GetLayoutV3BrandPageSearchSuggestionsResponse(
            viewLayout = viewLayout,
            requestId = requestId,
        )
    }
}
