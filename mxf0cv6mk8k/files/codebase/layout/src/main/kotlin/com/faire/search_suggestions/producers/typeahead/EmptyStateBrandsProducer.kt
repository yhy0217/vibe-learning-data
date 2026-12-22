package com.faire.search_suggestions.producers.typeahead

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * The brands the empty state fetches metadata for. Unlike typeahead there is no retrieved/display
 * split here, so these are exactly the brands that render.
 */
@Singleton
internal class EmptyStateBrandsProducer @Inject constructor() : Producer {
    @Produces
    @TypeaheadMetadataBrands
    fun produce(brandData: EmptyStateBrandDataResult): Map<Token<BRAND>, LayoutBrand> {
        return brandData.brands
    }
}
