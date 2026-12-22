package com.faire.product_detail_page.producers

import com.faire.address.toPriceGeoConstraint
import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.brand.promos.ProductData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.currencyOf
import com.faire.common.toToken
import com.faire.core.money.moneyOf
import com.faire.core.protos.findPrice
import com.faire.core.session.SessionData
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.money.MoneyChanger
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product.GeoSpecificPriceRetriever
import com.faire.product.PricesMap
import com.faire.product.ProductOptionPriceProvider
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ItemPromoPrice
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.iso3166.ISO3166Alpha3
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
internal class TesterPricesProducer @Inject constructor(
    private val brandProductPromoPriceCalculatorFactory: BrandProductPromoPriceCalculator.Factory,
    private val geoPriceSwapResolver: GeoPriceSwapResolver,
    private val geoSpecificPriceRetriever: GeoSpecificPriceRetriever,
    private val moneyChanger: MoneyChanger,
    private val productOptionPriceProvider: ProductOptionPriceProvider,
    private val userSessionCurrencyProvider: UserSessionCurrencyProvider,
) : Producer {
    @Produces
    fun produces(
        product: Product,
        sessionData: SessionData,
        brandProductPromoPriceCalculator: BrandProductPromoPriceCalculator?,
    ): TesterPrices {
        val brandToken = product.brandToken!!.toToken<BRAND>()
        val productToken = product.token!!.toToken<PRODUCT>()
        val userCurrency = userSessionCurrencyProvider.get()
        val swapPrices = geoPriceSwapResolver.shouldSwapPrices(sessionData)

        val testerPrice = countrySpecificTesterPrice(product, brandToken, swapPrices)
            ?.let { moneyChanger.convert(it, userCurrency) }
        val optionTesterPrices = product.options.asSequence()
            .filter { it.token != null }
            .associate { option ->
                option.token!!.toToken<PRODUCT_OPTION>() to optionTesterPrice(option, swapPrices, userCurrency)
            }

        val productData = ProductData(brandToken = brandToken, productToken = productToken, testerPrice = testerPrice)
        val calculator = (
            brandProductPromoPriceCalculator
                ?: brandProductPromoPriceCalculatorFactory.createForProducts(
                    products = setOf(productData.copy(testerPrice = null)),
                    retailerToken = sessionData.retailerToken,
                )
            ).takeUnless { it.isEmpty() }
        val targetCurrency = userCurrency.takeUnless { sessionData.isBrand }

        return TesterPrices(
            testerPrice = testerPrice,
            testerPromoPrice = calculator?.calculateTesterPromoPrice(productData, targetCurrency),
            options = optionTesterPrices.mapValues { (_, option) ->
                option.copy(
                    testerPromoPrice = option.testerPrice?.let { price ->
                        calculator?.calculateProductOptionPromoPrice(
                            product = productData,
                            price = price,
                            targetCurrency = targetCurrency,
                        )
                    },
                )
            },
        )
    }

    private fun countrySpecificTesterPrice(
        product: Product,
        brandToken: Token<BRAND>,
        swapPrices: Boolean,
    ): FaireMoney? {
        if (!swapPrices) {
            return product.testerPrice ?: product.testerPriceCents?.let { moneyOf(it, CurrencyUnit.USD) }
        }
        val prices = PricesMap(
            brandToken = brandToken,
            prices = product.testerPrices.asSequence()
                .filter { it.geoConstraint != null && it.testerPrice != null }
                .associate { it.geoConstraint!!.toPriceGeoConstraint() to it.testerPrice!! },
        )
        return geoSpecificPriceRetriever.get(prices = prices, retailerCountry = null, priceGeoConstraint = null)
    }

    private fun optionTesterPrice(
        option: ProductOption,
        swapPrices: Boolean,
        userCurrency: CurrencyUnit,
    ): OptionTesterPrices {
        val testerPrice = option.testerPrice ?: option.testerPriceCents?.let { moneyOf(it, CurrencyUnit.USD) }
        if (testerPrice == null || !hasPriceWithCurrency(option, swapPrices)) {
            return OptionTesterPrices(
                testerPrice = testerPrice,
                testerPriceCents = option.testerPriceCents,
                testerPromoPrice = null,
            )
        }
        val convertedTesterPrice = moneyChanger.convert(testerPrice, userCurrency)
        return OptionTesterPrices(
            testerPrice = convertedTesterPrice,
            testerPriceCents = convertedTesterPrice.amountCents,
            testerPromoPrice = null,
        )
    }

    private fun hasPriceWithCurrency(option: ProductOption, swapPrices: Boolean): Boolean {
        val usdPrice = option.findPrice(ISO3166Alpha3.USA)
        val (wholesalePrice, retailPrice) = when {
            option.wholesalePrice != null && option.retailPrice != null ->
                option.wholesalePrice to option.retailPrice
            usdPrice?.wholesalePrice != null && usdPrice.retailPrice != null ->
                usdPrice.wholesalePrice to usdPrice.retailPrice
            else -> option.wholesalePrice to option.retailPrice
        }
        val countryPrice = if (swapPrices) productOptionPriceProvider.get(option) else null
        val anyPrice = countryPrice?.wholesalePrice ?: wholesalePrice ?: countryPrice?.retailPrice ?: retailPrice
        return currencyOf(anyPrice?.currency) != null
    }

    data class TesterPrices(
        val testerPrice: FaireMoney?,
        val testerPromoPrice: ItemPromoPrice?,
        val options: Map<Token<PRODUCT_OPTION>, OptionTesterPrices>,
    )

    data class OptionTesterPrices(
        val testerPrice: FaireMoney?,
        val testerPriceCents: Long?,
        val testerPromoPrice: ItemPromoPrice?,
    )
}
