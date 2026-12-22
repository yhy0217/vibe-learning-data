package com.faire.carts.context_panel

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.core.context_panel.CartSection
import com.faire.core.context_panel.ContextPanelProductMapper
import com.faire.core.context_panel.ContextPanelProductMapper.ProductOrderDetails
import com.faire.core.context_panel.ContextPanelUserType
import com.faire.core.money.sumByFaireMoney
import com.faire.localization.CurrencyLocaleKey
import com.faire.localization.LocaleKey
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.money.MoneyChanger
import com.faire.money.convertCartItemTotalPrice
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
internal class CartContextPanelService @Inject constructor(
    private val dataFetcher: CartContextPanelDataFetcher,
    private val productMapper: ContextPanelProductMapper,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val stringTranslator: StringTranslator,
    private val moneyChanger: MoneyChanger,
    private val moneyFormatter: MoneyFormatter,
) {
    fun buildCartSection(
        userType: ContextPanelUserType,
        brandToken: Token<BRAND>,
        retailerToken: Token<RETAILER>,
        localeKey: LocaleKey,
    ): CartSection {
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        val cartProductData = dataFetcher.fetchProductData(brandToken, retailerToken, localeKey)
        val button = buildButton(userType, brandToken, urlFactory)

        val displayCurrency = when (userType) {
            ContextPanelUserType.RETAILER -> cartProductData.retailerCurrency
            ContextPanelUserType.BRAND -> cartProductData.shopCurrency
        }
        val enrichedProducts = if (displayCurrency != null) {
            cartProductData.products.map { enrichProductWithPricing(it, displayCurrency, localeKey) }
        } else {
            cartProductData.products
        }

        return CartSection(
            products = productMapper.buildProductTiles(
                enrichedProducts,
                userType,
                urlFactory,
            ),
            buttonText = button?.text,
            buttonUrl = button?.url,
        )
    }

    private fun enrichProductWithPricing(
        product: ProductOrderDetails,
        shopCurrency: CurrencyUnit,
        localeKey: LocaleKey,
    ): ProductOrderDetails {
        val includesTester = product.optionsOrderDetails.any { it.includesTester }
        val itemTotal = product.optionsOrderDetails.sumByFaireMoney(shopCurrency) { option ->
            moneyChanger.convertCartItemTotalPrice(
                singleItemPrice = option.singleItemPrice!!,
                quantity = option.quantity,
                testerPrice = option.testerPrice.takeIf { option.includesTester },
                currency = shopCurrency,
            )
        }
        return product.copy(
            itemTotalDisplayString = moneyFormatter.formatWithLocale(
                CurrencyLocaleKey.getCurrencyLocaleKeyFor(localeKey),
                itemTotal,
                showCents = MoneyFormatter.ShowCents.NONZERO,
            ),
            includesTester = includesTester,
        )
    }

    private fun buildButton(userType: ContextPanelUserType, brandToken: Token<BRAND>, urlFactory: UrlFactory): Button? {
        return when (userType) {
            ContextPanelUserType.BRAND -> null
            ContextPanelUserType.RETAILER -> {
                Button(
                    text = stringTranslator.get("context_panel.cart.button_text"),
                    url = urlFactory.brandCart(brandToken).toString(),
                )
            }
        }
    }

    private data class Button(val text: String, val url: String)
}
