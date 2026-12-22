package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.session.CoreUserSessionCurrencyProvider
import com.faire.core.session.SessionData
import com.faire.money.MoneyChanger
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product.ProductPriceProvider
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductOption
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductMaxOptionPriceProducer @Inject constructor(
    private val moneyChanger: MoneyChanger,
    private val productPriceProvider: ProductPriceProvider,
    private val userSessionCurrencyProvider: CoreUserSessionCurrencyProvider,
) : Producer {
    @Produces
    fun produces(
        productOptions: Map<Token<PRODUCT_OPTION>, ProductOption>,
        sessionData: SessionData,
    ): MaxOptionPrice {
        if (!sessionData.isLoggedIn) return NO_MAX_OPTION_PRICE

        val currency = userSessionCurrencyProvider.get()
        val price = productPriceProvider.getMaxOptionPriceForProductPage(
            options = productOptions.values,
            displayCurrency = currency,
        ) ?: return NO_MAX_OPTION_PRICE

        return MaxOptionPrice(
            wholesalePrice = price.wholesalePrice?.let { moneyChanger.convert(it, currency) },
            retailPrice = price.retailPrice?.let { moneyChanger.convert(it, currency) },
        )
    }

    data class MaxOptionPrice(
        val wholesalePrice: FaireMoney?,
        val retailPrice: FaireMoney?,
    )
}

private val NO_MAX_OPTION_PRICE = ProductMaxOptionPriceProducer.MaxOptionPrice(
    wholesalePrice = null,
    retailPrice = null,
)
