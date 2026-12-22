package com.faire.layout.retailer_assistant

import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.session.CurrentUser
import com.faire.layout.retailer_assistant.RetailerAssistantOptionPricer.ProductPricing
import com.faire.layout.retailer_assistant.RetailerAssistantVisiblePageProductsProducer.VisiblePageProducts
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
internal class RetailerAssistantOptionPricingProducer @Inject constructor(
    private val optionPricer: RetailerAssistantOptionPricer,
) : Producer {
    @Produces
    fun produces(
        @CurrentUser currency: CurrencyUnit,
        @VisiblePageProducts pageProductsByToken: Map<Token<PRODUCT>, RetailerAssistantPageProduct>,
        promoCalculator: BrandProductPromoPriceCalculator?,
    ): Map<Token<PRODUCT>, ProductPricing> {
        if (pageProductsByToken.isEmpty()) return mapOf()

        return optionPricer.price(
            products = pageProductsByToken.values,
            promoCalculator = promoCalculator?.takeUnless { it.isEmpty() },
            currency = currency,
        )
    }
}
