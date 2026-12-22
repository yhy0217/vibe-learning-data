package com.faire.product_detail_page.producers

import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.session.SessionData
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.pdp.producers.ShouldRedactTariffCodes
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.ProductOptionPricesRedactor
import com.faire.product_detail_page.ProductOptionSessionPricer
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher
import com.faire.products.inventory.maybeGetInventoryKey
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Option-level inventory is fetched live rather than read from the Layout replica: available units are
 * freshness-critical and deliberately never replicated (EVA-219).
 *
 * The tariff-code redaction below is currently a no-op in Layout, because `LayoutProductOption` carries neither
 * `tariffCode` nor `predictedTariffCode` and [LayoutProductToProductConverter] therefore leaves both null. It is
 * kept verbatim so the producer stays a literal move and starts redacting the moment those fields are replicated;
 * omitting it would be a silent hole at that point. Redacting an already-absent field is the safe direction.
 */
@Singleton
internal class ProductOptionsProducer @Inject constructor(
    private val productOptionAvailableInventoryFetcher: ProductOptionAvailableInventoryFetcher,
    private val productOptionSessionPricer: ProductOptionSessionPricer,
    private val userSessionCurrencyProvider: UserSessionCurrencyProvider,
) : Producer {
    @Produces
    fun produces(
        product: Product,
        @ShouldRedactTariffCodes shouldRedactTariffCodes: Boolean,
        sessionData: SessionData,
        brandProductPromoPriceCalculator: BrandProductPromoPriceCalculator?,
        testerPrices: TesterPricesProducer.TesterPrices,
    ): Map<Token<PRODUCT_OPTION>, ProductOption> {
        val options = product.options.asSequence().filter { it.token != null }
        val inventoryKeys = options.mapNotNullToSet { it.maybeGetInventoryKey() }
        val inventoryQuantityMap = productOptionAvailableInventoryFetcher.getAvailableUnits(inventoryKeys)
        val geoPrices = productOptionSessionPricer.geoPrices(options.toList(), sessionData)
        val currency = userSessionCurrencyProvider.get()
        val promo = brandProductPromoPriceCalculator?.takeUnless { it.isEmpty() }?.let { calculator ->
            ProductOptionSessionPricer.Promo(
                calculator = calculator,
                product = product,
                targetCurrency = currency.takeUnless { sessionData.isBrand },
            )
        }

        return options.associate { option ->
            val key = option.token!!.toToken<PRODUCT_OPTION>()

            var enhancedProductOption = option

            enhancedProductOption = if (enhancedProductOption.availableUnits == null) {
                val availableUnits = inventoryQuantityMap[enhancedProductOption.maybeGetInventoryKey()]
                enhancedProductOption.copy(availableUnits = availableUnits?.asNullableLong)
            } else {
                enhancedProductOption
            }

            enhancedProductOption = if (shouldRedactTariffCodes) {
                enhancedProductOption.copy(tariffCode = null, predictedTariffCode = null)
            } else {
                enhancedProductOption
            }

            enhancedProductOption = productOptionSessionPricer.price(
                option = enhancedProductOption,
                geoPrice = geoPrices[key],
                currency = currency,
                promo = promo,
                augmentPriceList = ProductOptionPricesRedactor.canSeeAllPrices(enhancedProductOption, sessionData),
            )

            enhancedProductOption = if (sessionData.isLoggedIn) {
                enhancedProductOption
            } else {
                enhancedProductOption.copy(
                    wholesalePrice = null,
                    wholesalePriceCents = null,
                    wholesalePromoPrice = null,
                )
            }

            enhancedProductOption = testerPrices.options[key]?.let { optionTesterPrices ->
                enhancedProductOption.copy(
                    testerPrice = optionTesterPrices.testerPrice,
                    testerPriceCents = optionTesterPrices.testerPriceCents,
                    testerPromoPrice = optionTesterPrices.testerPromoPrice,
                )
            } ?: enhancedProductOption

            return@associate key to enhancedProductOption
        }
    }
}
