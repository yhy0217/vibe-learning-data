package com.faire.brand_page_search_suggestions.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.layout.persistence.DbProduct.Companion.getProductsByTokens
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.LayoutProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@Singleton
internal class BrandPageSearchSuggestionProductDataProducer @Inject constructor(
    private val wireCache: WireCache,
) : Producer {
    override val timeout: Duration? = Duration.ofMillis(50)

    @Produces
    fun produce(partitioned: BrandPageSearchSuggestions): Map<Token<PRODUCT>, LayoutProduct> {
        val productTokens = partitioned.productSearchSuggestions.mapNotNull { suggestion ->
            suggestion.productToken?.takeIf { it.isNotBlank() }?.toToken<PRODUCT>()
        }
        if (productTokens.isEmpty()) return mapOf()
        return wireCache.getProductsByTokens(productTokens)
    }
}
