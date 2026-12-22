package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.search.filters.products.PreorderableProductUtils
import com.faire.search.filters.products.PreorderableProductUtils.PreorderableProductUtilsUser
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
internal class ShouldHidePreorderableProductProducer @Inject constructor(
    private val preorderableProductUtils: PreorderableProductUtils,
    private val preorderableProductUtilsUserProvider: ActionScoped<PreorderableProductUtilsUser>,
) : Producer {
    @Produces
    fun produces(brandToken: Token<BRAND>): Boolean {
        return brandToken in preorderableProductUtils.findBrandTokensHidingPreorders(
            preorderProductsUtilsUser = preorderableProductUtilsUserProvider.get(),
            brandTokens = listOf(brandToken),
        )
    }
}
