package com.faire.layout.product_page

import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.product.ProductExistsWithTokenFetcher
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.persistence.Transactor
import com.faire.proto.data.ProductPageLayoutRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class ProductPageCompilerContextResolver @Inject internal constructor(
    private val transactor: Transactor,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val productExistsWithTokenFetcher: ProductExistsWithTokenFetcher,
) {
    fun resolve(
        context: LayoutCompilerContext,
        request: ProductPageLayoutRequest?,
    ): LayoutCompilerContext {
        val productToken = context.identifier?.toToken<PRODUCT>() ?: return context
        transactor.callReplicaReadOnly { session ->
            if (!productExistsWithTokenFetcher.existsWithToken(session, productToken)) {
                throw ProductPageVisibilityValidator.productNotFound(productToken)
            }
        }

        val product = layoutEntitiesProvider.getLayoutProduct(productToken)
        ProductPageVisibilityValidator.requireProductVisible(context.sessionData, productToken, product)

        return context
            .setLayoutProduct(product)
            .setLayoutBrand(layoutEntitiesProvider.getLayoutBrand(product.brandToken!!.toToken()))
            .withParentImpressionId(request?.parentImpressionId)
    }
}
