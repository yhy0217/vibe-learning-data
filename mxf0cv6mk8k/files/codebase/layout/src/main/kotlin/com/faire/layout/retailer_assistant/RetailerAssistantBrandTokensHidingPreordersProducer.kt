package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.LayoutProduct
import com.faire.search.filters.products.PreorderableProductUtils
import com.faire.search.filters.products.PreorderableProductUtils.PreorderableProductUtilsUser
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton
import misk.scope.ActionScoped

/**
 * The candidate products' brands whose preorderable products the session cannot see.
 */
@Singleton
internal class RetailerAssistantBrandTokensHidingPreordersProducer @Inject constructor(
    private val preorderableProductUtils: PreorderableProductUtils,
    private val preorderableProductUtilsUserProvider: ActionScoped<PreorderableProductUtilsUser>,
) : Producer {
    @Produces
    fun produces(candidatesByToken: Map<Token<PRODUCT>, LayoutProduct>): Set<Token<BRAND>> {
        return preorderableProductUtils.findBrandTokensHidingPreorders(
            preorderProductsUtilsUser = preorderableProductUtilsUserProvider.get(),
            brandTokens = candidatesByToken.values.mapNotNull { it.brandToken?.toToken<BRAND>() },
        )
    }

    @Qualifier
    @Retention(AnnotationRetention.RUNTIME)
    @Target(AnnotationTarget.VALUE_PARAMETER)
    annotation class BrandTokensHidingPreorders
}
