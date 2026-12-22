package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.money.div
import com.faire.core.session.CurrentUser
import com.faire.core.session.SessionData
import com.faire.core.session.UserSessionLocation
import com.faire.enrichment.products.ProductEnrichmentBatchSizes.PRODUCT_PRICING_DATA_PRODUCER_BATCH_SIZE
import com.faire.enrichment.products.producers.ProductPromoPricesProducer
import com.faire.layout.purchasableOptions
import com.faire.money.MoneyChanger
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product.BaseProductPriceProvider.MinOrMax.MIN
import com.faire.product.BaseProductPriceProvider.PriceType.RETAIL
import com.faire.product.ProductOptionPriceProvider
import com.faire.product.ProductPriceProvider
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.LayoutProductOption
import com.faire.proto.data.Product
import com.faire.proto.geo.PriceGeoConstraint
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
class ProductPricingDataProducer @Inject internal constructor(
    private val productPriceProvider: ProductPriceProvider,
    private val productOptionPriceProvider: ProductOptionPriceProvider,
    private val moneyChanger: MoneyChanger,
) : Producer {
    @Produces
    fun produce(
        @Batched(PRODUCT_PRICING_DATA_PRODUCER_BATCH_SIZE) layoutProducts: List<LayoutProduct>,
        sessionData: SessionData,
        userSessionLocation: UserSessionLocation,
        @CurrentUser currency: CurrencyUnit,
    ): List<ProductPromoPricesProducer.ProductPricingData> {
        return produceForSession(
            layoutProducts = layoutProducts,
            isLoggedIn = !sessionData.isLoggedOut,
            userSessionLocation = userSessionLocation,
            currency = currency,
            sessionBrandToken = sessionData.brandOrEditAsBrandToken,
        )
    }

    fun produceForSession(
        layoutProducts: List<LayoutProduct>,
        isLoggedIn: Boolean,
        userSessionLocation: UserSessionLocation,
        currency: CurrencyUnit,
        sessionBrandToken: Token<BRAND>?,
    ): List<ProductPromoPricesProducer.ProductPricingData> {
        val sessionPriceGeoConstraint = userSessionLocation
            .country
            ?.let { PriceGeoConstraint(it.iso3166alpha3) }

        fun priceGeoConstraintFor(brandToken: Token<BRAND>): PriceGeoConstraint? =
            sessionPriceGeoConstraint.takeUnless { brandToken == sessionBrandToken }

        val optionsByToken = layoutProducts.asSequence()
            .flatMap { it.options }
            .associateBy { it.token!!.toToken<PRODUCT_OPTION>() }

        val priceOptions = layoutProducts.asSequence()
            .flatMap { it.options }
            .filter { it.lifecycleState == Product.LifecycleState.PUBLISHED }
            .map { option ->
                ProductOptionPriceProvider.ProductPriceOption(
                    optionToken = option.token!!.toToken(),
                    prices = option.prices,
                    brandToken = option.brandToken!!.toToken(),
                    lifecycleState = option.lifecycleState,
                )
            }

        val productOptionPrices = priceOptions
            .groupBy { priceGeoConstraintFor(it.brandToken) }
            .flatMap { (priceGeoConstraint, options) ->
                productOptionPriceProvider.getPrices(
                    options = options,
                    priceGeoConstraint = priceGeoConstraint,
                ).entries
            }
            .associate { it.toPair() }

        return layoutProducts.map { product ->
            val publishedOptions = product.options
                .filter { it.lifecycleState == Product.LifecycleState.PUBLISHED }
            val pricingOptions = product.purchasableOptions().ifEmpty { publishedOptions }

            val optionWholesaleAndRetailPrices = pricingOptions
                .map { option ->
                    val productOptionPrice = productOptionPrices[option.token!!.toToken()]

                    // At this point an option can be a fake prepack, items in prepacks can have different prices but we're
                    // returning the average price as an approximation since we've lost information about individual item price
                    val numUnits = option.unitCountPerCartItem
                    if (option.isPrepack && numUnits != null) {
                        Pair(
                            productOptionPrice?.wholesalePrice?.div(numUnits)?.let { moneyChanger.convert(it, currency) },
                            productOptionPrice?.retailPrice?.div(numUnits)?.let { moneyChanger.convert(it, currency) },
                        )
                    } else {
                        Pair(
                            productOptionPrice?.wholesalePrice?.let { moneyChanger.convert(it, currency) },
                            productOptionPrice?.retailPrice?.let { moneyChanger.convert(it, currency) },
                        )
                    }
                }
            val minOptionWholesalePrice = optionWholesaleAndRetailPrices.minByOrNull { (wholesalePrice, _) ->
                wholesalePrice?.amountCents ?: Long.MAX_VALUE
            }?.first
            val minOptionRetailPrice = optionWholesaleAndRetailPrices.minByOrNull { (_, retailPrice) ->
                retailPrice?.amountCents ?: Long.MAX_VALUE
            }?.second

            val productPriceOptions = pricingOptions.map { option ->
                ProductOptionPriceProvider.ProductPriceOption(
                    optionToken = option.token!!.toToken(),
                    prices = option.prices,
                    brandToken = option.brandToken!!.toToken(),
                    lifecycleState = option.lifecycleState,
                )
            }

            val minOptionTokenAndPrice = productPriceProvider.getPublishedPriceOptionTokenAndPrice(
                options = productPriceOptions,
                minOrMax = MIN,
                priceType = RETAIL,
                priceGeoConstraint = priceGeoConstraintFor(product.brandToken!!.toToken()),
            )
            ProductPromoPricesProducer.ProductPricingData(
                productToken = product.token!!.toToken(),
                brandToken = product.brandToken!!.toToken(),
                minOptionWholesalePrice = if (isLoggedIn) {
                    minOptionWholesalePrice
                } else {
                    null
                },
                minOptionRetailPrice = minOptionRetailPrice,
                minOptionBrandCode = minOptionTokenAndPrice?.optionToken?.let { optionToken ->
                    optionsByToken[optionToken]?.brandCode
                },
            )
        }
    }
}

fun String.isFakeProductOptionToken(): Boolean = startsWith(TokenType.PREPACK.prefix)

val LayoutProductOption.isPrepack: Boolean
    get() = token!!.isFakeProductOptionToken()
