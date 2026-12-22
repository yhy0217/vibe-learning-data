package com.faire.product.api

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.context_panel.GetSingleProductContextPanelResponse
import com.faire.product.ProductContextPanelFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RealProductContextPanelApi @Inject constructor(
    private val productContextPanelFetcher: ProductContextPanelFetcher,
) : ProductContextPanelApi {

    override fun getSingleProductContextPanel(productToken: Token<PRODUCT>): GetSingleProductContextPanelResponse {
        return GetSingleProductContextPanelResponse(
            productSection = productContextPanelFetcher.getProductContextPanel(productToken),
        )
    }
}
