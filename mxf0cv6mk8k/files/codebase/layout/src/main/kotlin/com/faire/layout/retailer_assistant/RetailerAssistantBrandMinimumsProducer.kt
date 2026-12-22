package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.session.CurrentUser
import com.faire.layout.retailer_assistant.RetailerAssistantBrandMinimumsLoader.BrandMinimumAmounts
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Retailer
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
internal class RetailerAssistantBrandMinimumsProducer @Inject constructor(
    private val minimumsLoader: RetailerAssistantBrandMinimumsLoader,
) : Producer {
    @Produces
    fun produces(
        @CurrentUser currency: CurrencyUnit,
        retailer: Retailer?,
        returnedBrands: List<LayoutBrand>,
    ): Map<Token<BRAND>, BrandMinimumAmounts> {
        if (retailer == null || returnedBrands.isEmpty()) return mapOf()

        return minimumsLoader.load(returnedBrands, retailer, currency)
    }
}
