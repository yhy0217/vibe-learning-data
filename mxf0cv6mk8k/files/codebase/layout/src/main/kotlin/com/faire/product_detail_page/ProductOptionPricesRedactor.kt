package com.faire.product_detail_page

import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.session.SessionData
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductPageResponse

internal object ProductOptionPricesRedactor {
    fun redact(response: ProductPageResponse, sessionData: SessionData?): ProductPageResponse {
        val product = response.product ?: return response
        return response.copy(
            product = product.copy(
                options = product.options.mapValues { (_, option) ->
                    if (canSeeAllPrices(option, sessionData)) option else option.copy(prices = listOf())
                },
            ),
        )
    }

    fun canSeeAllPrices(option: ProductOption, sessionData: SessionData?): Boolean {
        if (sessionData == null) return false
        if (sessionData.isEmployee) return true
        val brandToken = option.brandToken?.toToken<BRAND>() ?: return false
        return sessionData.isUserOf(brandToken)
    }
}
