package com.faire.layout.retailer_assistant

import com.faire.address.toPriceGeoConstraint
import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.brand.promos.ProductCustomizationData
import com.faire.brand.promos.ProductData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.currencyOf
import com.faire.common.toToken
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.currencyUnit
import com.faire.core.money.isPositiveAmount
import com.faire.core.money.plus
import com.faire.core.protos.filterActive
import com.faire.core.protos.isPurchasable
import com.faire.core.session.SessionDataProvider
import com.faire.money.MoneyChanger
import com.faire.product.GeoSpecificPriceRetriever
import com.faire.product.PricesMap
import com.faire.product_detail_page.LayoutProductToProductConverter.usaTesterPrice
import com.faire.product_detail_page.ProductOptionSessionPricer
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ItemPromoPrice
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductOption
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

private const val UNPARSEABLE_CURRENCY_LOG_KEY = "retailer-assistant-unparseable-price-currency"
private const val PRODUCT_TOKEN_LOG_KEY = "productToken"
private const val PRODUCT_OPTION_TOKEN_LOG_KEY = "productOptionToken"

private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.AI_TOOLS))
private val UNPRICED_OPTION = RetailerAssistantOptionPricer.OptionPrices(
    wholesalePrice = null,
    wholesalePromoPrice = null,
    retailPrice = null,
    estimatedMarginBps = null,
)

@Singleton
internal class RetailerAssistantOptionPricer @Inject constructor(
    private val productOptionSessionPricer: ProductOptionSessionPricer,
    private val geoSpecificPriceRetriever: GeoSpecificPriceRetriever,
    private val sessionDataProvider: SessionDataProvider,
    private val moneyChanger: MoneyChanger,
) {
    fun price(
        products: Collection<RetailerAssistantPageProduct>,
        promoCalculator: BrandProductPromoPriceCalculator?,
        currency: CurrencyUnit,
    ): Map<Token<PRODUCT>, ProductPricing> {
        val geoPrices = productOptionSessionPricer.geoPrices(
            options = products.flatMap { it.options }.filter { it.token != null },
            sessionData = sessionDataProvider.get(),
        )
        val requiredCustomizationsByProductToken = products.associate { (product) ->
            product.token!!.toToken<PRODUCT>() to product.customizations.filterActive().filter { it.required == true }
        }
        val customizationCharges = geoSpecificPriceRetriever.get(
            keysToPrices = requiredCustomizationsByProductToken.flatMap { (productToken, customizations) ->
                customizations.mapIndexed { index, customization ->
                    CustomizationKey(productToken, index) to customization.toChargePrices()
                }
            }.toMap(),
            retailerCountry = null,
            priceGeoConstraint = null,
        )
        val activePromoCalculator = promoCalculator?.takeUnless { it.isEmpty() }

        return products.associate { (product, options) ->
            val productToken = product.token!!.toToken<PRODUCT>()
            val promo = activePromoCalculator?.let { calculator ->
                ProductOptionSessionPricer.Promo(
                    calculator = calculator,
                    productData = ProductData(
                        brandToken = product.brandToken!!.toToken(),
                        productToken = productToken,
                        testerPrice = product.usaTesterPrice(),
                    ),
                    targetCurrency = currency,
                )
            }
            val surcharges = requiredCustomizationsByProductToken.getValue(productToken).indices.map { index ->
                customizationCharges[CustomizationKey(productToken, index)]
                    ?.inParsableCurrency(PRODUCT_TOKEN_LOG_KEY, productToken.id)
                    ?.let { listCharge ->
                        Surcharge(
                            listCharge = listCharge,
                            paidCharge = promo
                                ?.calculator
                                ?.calculateCustomizationPromoPrice(
                                    product = promo.productData,
                                    customization = ProductCustomizationData(additionalCharge = listCharge),
                                    targetCurrency = null,
                                )
                                ?.discountedItemPrice
                                ?: listCharge,
                        )
                    }
            }.takeIf { charges -> charges.none { it == null } }?.filterNotNull()
            val requiredCustomizationMinOrderQuantity = requiredCustomizationsByProductToken
                .getValue(productToken)
                .mapNotNull { it.minOrderQuantity }
                .maxOrNull()
            val optionPrices = options.map { option ->
                option to option.resolvePrices(geoPrices, currency, promo, surcharges)
            }
            val allowSalesWhenOutOfStock = product.allowSalesWhenOutOfStock == true
            productToken to ProductPricing(
                optionPricesByToken = optionPrices
                    .mapNotNull { (option, prices) ->
                        val optionToken = option.token?.toToken<PRODUCT_OPTION>() ?: return@mapNotNull null
                        optionToken to (prices?.optionPrices ?: UNPRICED_OPTION)
                    }
                    .toMap(),
                ranges = RetailerAssistantPriceRangeCalculator.calculate(
                    options = optionPrices.map { (option, prices) ->
                        RetailerAssistantPriceRangeCalculator.OptionInput(
                            purchasable = option.isPurchasable(allowSalesWhenOutOfStock),
                            inStock = RetailerAssistantOptionStockCalculator.isInStock(option, allowSalesWhenOutOfStock),
                            unitCountPerCartItem = option.unitCountPerCartItem ?: 1L,
                            minCartItems = RetailerAssistantOrderMinimums.minCartItems(
                                option = option,
                                product = product,
                                requiredCustomizationMinOrderQuantity = requiredCustomizationMinOrderQuantity,
                            ),
                            prices = prices?.calculatorPrices,
                        )
                    },
                    toSessionCurrency = { productOptionSessionPricer.toSessionCurrency(it, currency) },
                ),
            )
        }
    }

    private fun ProductOption.resolvePrices(
        geoPrices: Map<Token<PRODUCT_OPTION>, ProductOption.Price?>,
        currency: CurrencyUnit,
        promo: ProductOptionSessionPricer.Promo?,
        surcharges: List<Surcharge>?,
    ): ResolvedPrices? {
        if (surcharges == null) return null
        val geoPrice = token?.let { geoPrices[it.toToken()] }
        val native = productOptionSessionPricer.nativePrice(option = this, geoPrice = geoPrice, promo = promo)
        val nativeWholesale = native.wholesalePrice?.inParsableCurrency(PRODUCT_OPTION_TOKEN_LOG_KEY, token)
            ?: return null
        val nativeCurrency = nativeWholesale.currencyUnit()
        val nativeItemPromo = positivePromo(promo, native)
        val calculatorPrices = RetailerAssistantPriceRangeCalculator.Prices(
            optionWholesale = nativeWholesale,
            listWholesale = surcharges.fold(nativeWholesale) { total, surcharge ->
                total + moneyChanger.convert(surcharge.listCharge, nativeCurrency)
            },
            promoWholesale = nativeItemPromo?.discountedItemPrice?.let { promoPrice ->
                surcharges.fold(promoPrice) { total, surcharge ->
                    total + moneyChanger.convert(surcharge.paidCharge, nativeCurrency)
                }
            },
            retail = native.retailPrice?.inParsableCurrency(PRODUCT_OPTION_TOKEN_LOG_KEY, token),
            discountBps = nativeItemPromo?.discountBps,
        )
        val display = productOptionSessionPricer.price(
            option = this,
            geoPrice = geoPrice,
            currency = currency,
            promo = promo,
            augmentPriceList = false,
        )
        val displayItemPromo = positivePromo(promo, display)

        return ResolvedPrices(
            optionPrices = OptionPrices(
                wholesalePrice = display.wholesalePrice?.takeIf { it.isPositiveAmount() },
                wholesalePromoPrice = displayItemPromo?.let { itemPromo ->
                    ItemPromoPrice(
                        discountedItemPrice = itemPromo.discountedItemPrice,
                        discountBps = itemPromo.discountBps,
                    )
                },
                retailPrice = display.retailPrice?.takeIf { it.isPositiveAmount() },
                estimatedMarginBps = RetailerAssistantPriceRangeCalculator.estimatedMarginBps(calculatorPrices),
            ),
            calculatorPrices = calculatorPrices,
        )
    }

    private fun positivePromo(promo: ProductOptionSessionPricer.Promo?, option: ProductOption): ItemPromoPrice? {
        if (promo == null) return null

        return option.wholesalePromoPrice?.takeIf { it.discountedItemPrice?.isPositiveAmount() == true }
    }

    private fun FaireMoney.inParsableCurrency(tokenLogKey: String, token: String?): FaireMoney? {
        if (currencyOf(currency) != null) return this
        slowLogger.warn(
            key = UNPARSEABLE_CURRENCY_LOG_KEY,
            messageSupplier = { "Dropping a Retailer Assistant price in an unparseable currency" },
            metadataSupplier = {
                CustomLogDetails.metadata(tokenLogKey to token.orEmpty(), "priceCurrency" to currency.orEmpty())
            },
        )
        return null
    }

    private fun ProductCustomization.toChargePrices(): PricesMap<FaireMoney> {
        return PricesMap(
            brandToken = brandToken!!.toToken<BRAND>(),
            prices = additionalCharges
                .filter { it.geoConstraint != null && it.additionalCharge != null }
                .associate { it.geoConstraint!!.toPriceGeoConstraint() to it.additionalCharge!! },
        )
    }

    private data class CustomizationKey(
        val productToken: Token<PRODUCT>,
        val index: Int,
    )

    private data class Surcharge(
        val listCharge: FaireMoney,
        val paidCharge: FaireMoney,
    )

    private data class ResolvedPrices(
        val optionPrices: OptionPrices,
        val calculatorPrices: RetailerAssistantPriceRangeCalculator.Prices,
    )

    data class OptionPrices(
        val wholesalePrice: FaireMoney?,
        val wholesalePromoPrice: ItemPromoPrice?,
        val retailPrice: FaireMoney?,
        val estimatedMarginBps: Long?,
    )

    data class ProductPricing(
        val optionPricesByToken: Map<Token<PRODUCT_OPTION>, OptionPrices>,
        val ranges: RetailerAssistantPriceRangeCalculator.PriceRanges?,
    )
}
