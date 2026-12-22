package com.faire.product_detail_page

import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.brand.promos.ProductData
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.currencyOf
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.invariant.Invariant
import com.faire.core.protos.findPrice
import com.faire.core.session.SessionData
import com.faire.money.MoneyChanger
import com.faire.product.ProductOptionPriceProvider
import com.faire.product_detail_page.producers.GeoPriceSwapResolver
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.iso3166.ISO3166Alpha3
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

private val logger = Logger.getLogger(ProductArea.PRODUCT_PAGE)

/**
 * Resolves geo prices, session currency conversion, and promo prices for PDP product options.
 *
 * [convert] converts only top-level option prices to the session currency and leaves `option.prices`
 * entries in their native currencies, while `augmentPriceList = true` passes `promo.targetCurrency`
 * (`null` for brands, session currency for employees) when computing each entry's `wholesalePromoPrice`.
 * Any `option.prices` entry that already has a `wholesalePromoPrice` records an invariant violation;
 * its existing value is replaced when the calculator returns a promo price and kept when it returns null.
 */
@Singleton
internal class ProductOptionSessionPricer @Inject constructor(
    private val geoPriceSwapResolver: GeoPriceSwapResolver,
    private val moneyChanger: MoneyChanger,
    private val productOptionPriceProvider: ProductOptionPriceProvider,
    invariantFactory: Invariant.Factory,
) {
    private val invariant = invariantFactory.create(logger)

    fun geoPrices(
        options: List<ProductOption>,
        sessionData: SessionData?,
    ): Map<Token<PRODUCT_OPTION>, ProductOption.Price?> {
        if (sessionData != null && !geoPriceSwapResolver.shouldSwapPrices(sessionData)) {
            return mapOf()
        }
        return productOptionPriceProvider.get(options)
    }

    fun price(
        option: ProductOption,
        geoPrice: ProductOption.Price?,
        currency: CurrencyUnit,
        promo: Promo?,
        augmentPriceList: Boolean,
    ): ProductOption {
        return withPromo(
            option = convert(option.withUsaPrices().withPrice(geoPrice), currency),
            promo = promo,
            targetCurrency = promo?.targetCurrency,
            augmentPriceList = augmentPriceList,
        )
    }

    fun nativePrice(
        option: ProductOption,
        geoPrice: ProductOption.Price?,
        promo: Promo?,
    ): ProductOption {
        return withPromo(
            option = option.withUsaPrices().withPrice(geoPrice),
            promo = promo,
            targetCurrency = null,
            augmentPriceList = false,
        )
    }

    fun toSessionCurrency(money: FaireMoney, currency: CurrencyUnit): FaireMoney {
        if (currencyOf(money.currency) == null) {
            return money
        }
        return moneyChanger.convert(money, currency)
    }

    private fun withPromo(
        option: ProductOption,
        promo: Promo?,
        targetCurrency: CurrencyUnit?,
        augmentPriceList: Boolean,
    ): ProductOption {
        if (promo == null) {
            return option
        }
        return option.copy(
            wholesalePromoPrice = option.wholesalePrice?.let { wholesalePrice ->
                promo.calculator.calculateProductOptionPromoPrice(
                    product = promo.productData,
                    price = wholesalePrice,
                    targetCurrency = targetCurrency,
                )
            },
            prices = if (augmentPriceList) {
                option.prices.map { price ->
                    augmentPrice(option = option, price = price, promo = promo, targetCurrency = targetCurrency)
                }
            } else {
                option.prices
            },
        )
    }

    private fun augmentPrice(
        option: ProductOption,
        price: ProductOption.Price,
        promo: Promo,
        targetCurrency: CurrencyUnit?,
    ): ProductOption.Price {
        val wholesalePrice = price.wholesalePrice ?: return price

        val wholesalePromoPrice = promo.calculator.calculateProductOptionPromoPrice(
            product = promo.productData,
            price = wholesalePrice,
            targetCurrency = targetCurrency,
        )

        val existingPromoPrice = price.wholesalePromoPrice
        if (existingPromoPrice != null) {
            invariant.recordInvariantViolationWithKey(
                key = "pdp-option-price-already-has-promo",
                message = "Option price already had wholesalePromoPrice before augmentation",
                logMetadata = mapOf(LogMetadataKeys.PRODUCT_TOKEN to option.productToken.orEmpty()) +
                    CustomLogDetails.metadata(
                        "productOptionToken" to option.token.orEmpty(),
                        "brandPromoToken" to existingPromoPrice.brandPromoToken.orEmpty(),
                    ),
            )
        }

        return wholesalePromoPrice?.let { price.copy(wholesalePromoPrice = it) } ?: price
    }

    private fun convert(option: ProductOption, currency: CurrencyUnit): ProductOption {
        val anyPrice = option.wholesalePrice ?: option.retailPrice ?: return option
        if (currencyOf(anyPrice.currency) == null) return option

        val wholesalePrice = option.wholesalePrice?.let { moneyChanger.convert(it, currency) }
        val retailPrice = option.retailPrice?.let { moneyChanger.convert(it, currency) }
        return option.copy(
            wholesalePrice = wholesalePrice,
            wholesalePriceCents = wholesalePrice?.amountCents,
            retailPrice = retailPrice,
            retailPriceCents = retailPrice?.amountCents,
        )
    }

    class Promo private constructor(
        val calculator: BrandProductPromoPriceCalculator,
        val targetCurrency: CurrencyUnit?,
        productData: Lazy<ProductData>,
    ) {
        constructor(
            calculator: BrandProductPromoPriceCalculator,
            product: Product,
            targetCurrency: CurrencyUnit?,
        ) : this(calculator, targetCurrency, lazy { ProductData.fromProduct(product) })

        constructor(
            calculator: BrandProductPromoPriceCalculator,
            productData: ProductData,
            targetCurrency: CurrencyUnit?,
        ) : this(calculator, targetCurrency, lazyOf(productData))

        val productData: ProductData by productData
    }
}

private fun ProductOption.withUsaPrices(): ProductOption {
    if (wholesalePrice != null && retailPrice != null) return this
    val usaPrice = findPrice(ISO3166Alpha3.USA)
    val usaWholesalePrice = usaPrice?.wholesalePrice ?: return this
    val usaRetailPrice = usaPrice.retailPrice ?: return this
    return copy(
        wholesalePrice = usaWholesalePrice,
        wholesalePriceCents = usaWholesalePrice.amountCents,
        retailPrice = usaRetailPrice,
        retailPriceCents = usaRetailPrice.amountCents,
    )
}

private fun ProductOption.withPrice(price: ProductOption.Price?): ProductOption {
    val geoWholesalePrice = price?.wholesalePrice
    val geoRetailPrice = price?.retailPrice
    return copy(
        wholesalePrice = geoWholesalePrice ?: wholesalePrice,
        wholesalePriceCents = geoWholesalePrice?.amountCents ?: wholesalePriceCents,
        retailPrice = geoRetailPrice ?: retailPrice,
        retailPriceCents = geoRetailPrice?.amountCents ?: retailPriceCents,
    )
}
