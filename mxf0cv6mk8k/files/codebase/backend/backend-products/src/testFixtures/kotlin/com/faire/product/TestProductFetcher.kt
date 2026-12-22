package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class TestProductFetcher @Inject internal constructor(
    private val enhancedProductFetcher: EnhancedProductFetcher,
    private val transactor: Transactor,
) {
    fun fetchProduct(
        productToken: Token<PRODUCT>,
        includeInactivePrepacks: Boolean = false,
        includeNotForIndividualSaleOptions: Boolean = false,
        includeBackordered: Boolean = false,
        includeTranslationOverrides: Boolean = false,
    ): Product {
        return fetchEnhancedProduct(
            productToken = productToken,
            includeInactivePrepacks = includeInactivePrepacks,
            includeNotForIndividualSaleOptions = includeNotForIndividualSaleOptions,
            includeBackordered = includeBackordered,
            includeTranslationOverrides = includeTranslationOverrides,
        ).product
    }

    fun fetchPrePacks(
        productToken: Token<PRODUCT>,
        includeInactivePrepacks: Boolean = false,
    ): List<ProductCollection> {
        return fetchEnhancedProduct(
            productToken = productToken,
            includeInactivePrepacks = includeInactivePrepacks,
            includeNotForIndividualSaleOptions = true,
            includeBackordered = true,
            includeTranslationOverrides = false,
        ).prePacks
    }

    private fun fetchEnhancedProduct(
        productToken: Token<PRODUCT>,
        includeInactivePrepacks: Boolean,
        includeNotForIndividualSaleOptions: Boolean,
        includeBackordered: Boolean,
        includeTranslationOverrides: Boolean,
    ): EnhancedProductFetcher.EnhancedProductData {
        return transactor.callReplicaReadOnly { session ->
            enhancedProductFetcher.getEnhancedProduct(
                session = session,
                productToken = productToken,
                overrideLocaleKey = null,
                includeInactivePrepacks = includeInactivePrepacks,
                mergePrepacksIntoOptions = false,
                includeNotForIndividualSaleOptions = includeNotForIndividualSaleOptions,
                includeBackordered = includeBackordered,
                includeTranslationOverrides = includeTranslationOverrides,
            )
        }
    }
}
