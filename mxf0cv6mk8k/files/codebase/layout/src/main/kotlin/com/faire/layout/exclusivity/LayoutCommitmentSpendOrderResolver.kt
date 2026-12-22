package com.faire.layout.exclusivity

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.exclusivity_agreement.CommitmentSpendAmountCalculator
import com.faire.exclusivity_agreement.CommitmentSpendBrandOrder
import com.faire.exclusivity_agreement.CommitmentSpendOrderAmount
import com.faire.exclusivity_agreement.CommitmentSpendOrderLevelDiscount
import com.faire.layout.persistence.BrandOrderCurrencyConversionRateRow
import com.faire.layout.persistence.ExclusivityCommitmentSpendBrandOrderRow
import com.faire.money.MoneyChanger
import com.faire.money.MoneyChangerConversionRateRetriever
import com.faire.orders.currency_conversion.MoneyChangerConversionRateRetrieverExtensions.Companion.CREATION_EVENTS
import com.faire.proto.data.CurrencyConversionRate
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.EXCLUSIVITY))

/**
 * Turns replicated brand order rows into `CommitmentSpendAmountCalculator` inputs. Returns null rather than a partial
 * figure when a row is missing data, since dropping or zeroing an order would understate spend.
 */
@Singleton
internal class LayoutCommitmentSpendOrderResolver @Inject constructor(
    private val conversionRateRetriever: MoneyChangerConversionRateRetriever,
    private val moneyChanger: MoneyChanger,
) {
    /**
     * Keeps the [candidates] whose spend falls in [startAt]..[endAt], dating split orders by their original's creation.
     * A split whose original is missing from [originalCreatedAtByToken] is dated by its own creation, as the monolith's
     * left join to the original does.
     */
    fun selectOrdersInWindow(
        candidates: List<ExclusivityCommitmentSpendBrandOrderRow>,
        originalCreatedAtByToken: Map<Token<BRAND_ORDER>, DateTime>,
        startAt: DateTime,
        endAt: DateTime,
    ): List<ExclusivityCommitmentSpendBrandOrderRow> {
        return candidates.filter { candidate ->
            val datedAt = candidate.originalBrandOrderToken?.let { originalCreatedAtByToken[it] }
                ?: candidate.sourceCreatedAt
            !datedAt.isBefore(startAt) && !datedAt.isAfter(endAt)
        }
    }

    /**
     * The order's spend in its retailer currency and its rate to [brandCurrency]. The brand-funded order-level
     * discounts are the monolith order calculator's evaluated amounts, carried on the order's summary.
     */
    fun resolveOrderAmount(
        order: ExclusivityCommitmentSpendBrandOrderRow,
        conversionRates: List<BrandOrderCurrencyConversionRateRow>,
        brandCurrency: CurrencyUnit,
    ): CommitmentSpendOrderAmount? {
        val retailerCurrency = order.retailerCurrency ?: return null
        val itemsTotalMinor = order.retailerItemsTotalAfterItemLevelDiscountMinor ?: return null
        val brandFundedDiscountsMinor = order.retailerBrandFundedOrderLevelDiscountsMinor ?: return null
        val brandToRetailerRate = resolveBrandToRetailerRate(
            order = order,
            brandCurrency = brandCurrency,
            retailerCurrency = retailerCurrency,
            conversionRates = conversionRates,
        )

        return CommitmentSpendAmountCalculator.calculateOrderAmount(
            order = CommitmentSpendBrandOrder(
                retailerCurrency = retailerCurrency,
                retailerItemsTotalAfterItemLevelDiscounts = moneyOf(itemsTotalMinor, retailerCurrency),
                orderLevelDiscounts = listOf(
                    CommitmentSpendOrderLevelDiscount(
                        retailerAmount = moneyOf(brandFundedDiscountsMinor, retailerCurrency),
                        isBrandFunded = true,
                    ),
                ),
                brandToRetailerExchangeRate = brandToRetailerRate,
            ),
            brandCurrency = brandCurrency,
            historicalRetailerToBrandRate = {
                error("A rate directed from the brand currency is always reversed, never replaced by a historical one")
            },
        )
    }

    /**
     * The order's brand-to-retailer rate, falling back as the monolith's order calculator does: the stored rate
     * (the first currency-pair match across [CREATION_EVENTS], or the identity when the currencies match), then the
     * saved rate at the order's creation, then the live rate. A brand that has since changed currency has no stored
     * match, so it takes the saved rate at creation.
     */
    private fun resolveBrandToRetailerRate(
        order: ExclusivityCommitmentSpendBrandOrderRow,
        brandCurrency: CurrencyUnit,
        retailerCurrency: CurrencyUnit,
        conversionRates: List<BrandOrderCurrencyConversionRateRow>,
    ): CurrencyConversionRate {
        return resolveStoredBrandToRetailerRate(brandCurrency, retailerCurrency, conversionRates)
            ?: moneyChanger.getHistoricalRate(brandCurrency, retailerCurrency, order.sourceCreatedAt)
            ?: run {
                slowLogger.warn(
                    key = "commitment-spend-live-rate-fallback",
                    messageSupplier = { "No stored or saved brand-to-retailer rate for an order, using the live rate" },
                    metadataSupplier = {
                        mapOf(
                            "brandOrderToken" to order.token.id,
                            "brandCurrency" to brandCurrency.code,
                            "retailerCurrency" to retailerCurrency.code,
                        )
                    },
                )
                moneyChanger.getRate(brandCurrency, retailerCurrency)
            }
    }

    private fun resolveStoredBrandToRetailerRate(
        brandCurrency: CurrencyUnit,
        retailerCurrency: CurrencyUnit,
        conversionRates: List<BrandOrderCurrencyConversionRateRow>,
    ): CurrencyConversionRate? {
        val ratesByEvent = conversionRates.associateBy { it.event }
        return conversionRateRetriever.getDirectionalConversionRate(
            fromCurrency = brandCurrency,
            toCurrency = retailerCurrency,
            retrieveUndirectedRate = {
                conversionRateRetriever.retrieveUndirectedRateFromList(
                    fromCurrency = brandCurrency,
                    toCurrency = retailerCurrency,
                    currencyConversionRates = CREATION_EVENTS.mapNotNull { ratesByEvent[it] }.map { rate ->
                        CurrencyConversionRate(
                            fromCurrency = rate.fromCurrency.code,
                            toCurrency = rate.toCurrency.code,
                            rate = rate.rate,
                        )
                    },
                )
            },
        )
    }
}
