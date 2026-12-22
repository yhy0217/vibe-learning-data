package com.faire.brand_page_search_suggestions.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.WireCache
import com.faire.layout.persistence.DbBrand.Companion.getBrand
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.layout.LayoutBrand
import com.faire.search.FaireSourceSuggestionCorpus
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@Singleton
internal class BrandPageSearchSuggestionBrandDataProducer @Inject constructor(
    private val wireCache: WireCache,
) : Producer {
    override val timeout: Duration? = Duration.ofMillis(50)

    @Produces
    fun produce(brandToken: Token<BRAND>): LayoutBrand? {
        if (FaireSourceSuggestionCorpus.isFaireSource(brandToken)) {
            return null
        }
        return wireCache.getBrand(brandToken)
    }
}
