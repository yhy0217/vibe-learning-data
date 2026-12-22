package com.faire.product.api

import com.faire.api.requireRequest
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.product.ProductsReadService
import com.faire.proto.data.GetProductsPreviewForMessengerRequest
import com.faire.proto.data.GetProductsPreviewForMessengerResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RealProductMessengerPreviewApi @Inject constructor(
    private val productsReadService: ProductsReadService,
) : ProductMessengerPreviewApi {

    override fun getProductsPreviewForMessenger(
        request: GetProductsPreviewForMessengerRequest,
    ): GetProductsPreviewForMessengerResponse {
        val productTokens = request.productTokens.mapToSet { it.toToken<PRODUCT>() }
        requireRequest(productTokens.isNotEmpty()) { "No product tokens were specified" }
        return productsReadService.fetchMessengerProductPreviews(productTokens)
    }
}
