package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.retailers.ProductSellThroughRatesProvider
import com.faire.retailers.SellThroughRate
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductSellThroughRateProducer @Inject constructor(
    private val productSellThroughRatesProvider: ProductSellThroughRatesProvider,
) : Producer {
    @Produces
    fun produces(productToken: Token<PRODUCT>, sessionData: SessionData): SellThroughRate? {
        if (sessionData.isLoggedOut) return null

        return productSellThroughRatesProvider.get(setOf(productToken))[productToken]
    }
}
