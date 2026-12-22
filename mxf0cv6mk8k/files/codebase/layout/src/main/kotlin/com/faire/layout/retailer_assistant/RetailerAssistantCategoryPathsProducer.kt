package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapNotNullToSet
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.LayoutProduct
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

@Singleton
internal class RetailerAssistantCategoryPathsProducer @Inject constructor(
    private val categoryPathLoader: RetailerAssistantCategoryPathLoader,
) : Producer {
    @Produces
    fun produces(candidatesByToken: Map<Token<PRODUCT>, LayoutProduct>): Map<String, String> {
        return categoryPathLoader.load(candidatesByToken.values.mapNotNullToSet { it.taxonomyType?.token })
    }

    @Qualifier
    @Retention(AnnotationRetention.RUNTIME)
    @Target(AnnotationTarget.VALUE_PARAMETER)
    annotation class CategoryPathsByTaxonomyTypeToken
}
