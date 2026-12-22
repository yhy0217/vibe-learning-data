package com.faire.catalogs.products.service

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.brand.api.ProductApiAuthorizationHelper
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.proto.InternalGetPotentiallyDeletedProductOptionRequest
import com.faire.catalogs.proto.InternalGetPotentiallyDeletedProductOptionResponse
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.EXTERNAL_API_PRODUCTS)
@Singleton
internal class InternalGetPotentiallyDeletedProductOptionActionHelper @Inject constructor(
    private val transactor: Transactor,
    private val productApiAuthorizationHelper: ProductApiAuthorizationHelper,
    private val wireAdapter: WireAdapter,
) {
    fun internalGetPotentiallyDeletedProductOption(
        request: InternalGetPotentiallyDeletedProductOptionRequest,
    ): InternalGetPotentiallyDeletedProductOptionResponse {
        val brandToken = requireRequestNotNull(request.brandToken) { "brandToken is required." }
        val productToken = request.productToken?.toToken<PRODUCT>()
        val productOptionToken = requireRequestNotNull(request.productOptionToken?.toToken<PRODUCT_OPTION>()) {
            "productOptionToken is required."
        }

        productApiAuthorizationHelper.checkCallerAccessToOptions(
            brandToken = brandToken.toToken(),
            optionTokens = listOf(productOptionToken),
        )

        val option = transactor.callPrimaryReadOnly { session ->
            val dbOption = ProductOptionQueries.findByToken(session, productOptionToken)
            if (request.productToken != null && dbOption.productToken != productToken) {
                throw notFound(entityToken = productOptionToken, message = "Product option not found.")
            }
            wireAdapter.toWire(dbOption)
        }

        return InternalGetPotentiallyDeletedProductOptionResponse(
            productOption = option,
        )
    }
}
