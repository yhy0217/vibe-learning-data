package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.enrichment.products.ProductEnrichmentBatchSizes.PRODUCT_LOCALIZED_DATA_BATCH_SIZE
import com.faire.layout.persistence.LocalizedProductDataProvider
import com.faire.layout.persistence.LocalizedProductDataProvider.LocalizedData
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

// TODO: merge this into LayoutProductAutoCapitalizationValuesProducer after some time
@Singleton
class LayoutLocalizedProductDataProducer @Inject internal constructor(
    private val localizedProductDataProvider: LocalizedProductDataProvider,
) : Producer {
    @Produces
    fun produces(
        @Batched(PRODUCT_LOCALIZED_DATA_BATCH_SIZE) productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, LocalizedData> {
        return localizedProductDataProvider.getLocalizedData(productTokens.toList())
    }
}
