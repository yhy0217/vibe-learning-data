package com.faire.product_detail_page.producers

import com.faire.catalogs.products.ApparelCategoryProductCache
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class IsProductEligibleForVerticalImageryProducer @Inject constructor(
    private val apparelCategoryProductCache: ApparelCategoryProductCache,
) : Producer {
    @Produces
    fun produces(productToken: Token<PRODUCT>): Boolean = apparelCategoryProductCache.isApparelCategoryProduct(productToken)
}
