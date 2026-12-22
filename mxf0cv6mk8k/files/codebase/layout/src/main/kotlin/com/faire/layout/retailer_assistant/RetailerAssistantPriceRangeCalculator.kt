package com.faire.layout.retailer_assistant

import com.faire.core.money.divide
import com.faire.core.money.isPositiveAmount
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Int64Range
import com.faire.proto.data.MoneyRange
import java.math.BigDecimal
import java.math.RoundingMode

private val BASIS_POINTS = BigDecimal(10_000)

internal object RetailerAssistantPriceRangeCalculator {
    fun calculate(
        options: List<OptionInput>,
        toSessionCurrency: (FaireMoney) -> FaireMoney,
    ): PriceRanges? {
        val candidates = options.filter { it.purchasable }.ifEmpty { options }
        val pool = candidates.mapNotNull { toPricedOption(it, toSessionCurrency) }
        if (pool.isEmpty()) {
            return null
        }

        val promoOptions = pool.mapNotNull { it.displayPromo }
        val inStockPool = pool.filter { it.option.purchasable && it.option.inStock }
        val wholesalePriceRange = moneyRange(pool.map { it.perUnitListWholesale }) ?: return null
        val minimum = minimumOrder(pool, toSessionCurrency)

        return PriceRanges(
            wholesalePriceRange = wholesalePriceRange,
            wholesalePromoPriceRange = moneyRange(promoOptions.map { it.perUnitPromo }),
            inStockWholesalePriceRange = moneyRange(inStockPool.map { it.perUnitListWholesale }),
            inStockWholesalePromoPriceRange = moneyRange(inStockPool.mapNotNull { it.displayPromo?.perUnitPromo }),
            discountBps = promoOptions.mapTo(mutableSetOf()) { it.discountBps }.singleOrNull(),
            retailPriceRange = moneyRange(pool.mapNotNull { displayPerUnitRetail(it, toSessionCurrency) }),
            estimatedMarginBpsRange = pool
                .mapNotNull { estimatedMarginBps(it.prices) }
                .takeIf { it.isNotEmpty() }
                ?.let { margins -> Int64Range(lowerBound = margins.min(), upperBound = margins.max()) },
            minOrderableUnits = minimum.units,
            minOrderableAmount = minimum.amount,
        )
    }

    fun estimatedMarginBps(prices: Prices): Long? {
        if (!prices.optionWholesale.isPositiveAmount()) {
            return null
        }
        val retail = prices.retail ?: return null
        val retailCents = retail.amountCents?.takeIf { it > 0L } ?: return null
        val paidWholesale = paidWholesale(prices)
        val paidWholesaleCents = paidWholesale.amountCents?.takeIf { it > 0L } ?: return null
        if (retail.currency != paidWholesale.currency) {
            return null
        }
        return BigDecimal(retailCents - paidWholesaleCents)
            .multiply(BASIS_POINTS)
            .divide(BigDecimal(retailCents), 0, RoundingMode.HALF_UP)
            .longValueExact()
    }

    private fun toPricedOption(
        option: OptionInput,
        toSessionCurrency: (FaireMoney) -> FaireMoney,
    ): PricedOption? {
        val prices = option.prices ?: return null
        if (!prices.optionWholesale.isPositiveAmount() || !prices.listWholesale.isPositiveAmount()) {
            return null
        }
        val convertedOptionWholesale = toSessionCurrency(prices.optionWholesale)
        if (!convertedOptionWholesale.isPositiveAmount()) {
            return null
        }
        val convertedListWholesale = if (prices.listWholesale == prices.optionWholesale) {
            convertedOptionWholesale
        } else {
            toSessionCurrency(prices.listWholesale)
        }
        if (!convertedListWholesale.isPositiveAmount()) {
            return null
        }
        return PricedOption(
            option = option,
            prices = prices,
            perUnitListWholesale = toPerUnitConverted(
                option = option,
                cartItemPrice = prices.listWholesale,
                convertedCartItemPrice = convertedListWholesale,
                toSessionCurrency = toSessionCurrency,
            ),
            displayPromo = activeDisplayPromo(option, prices, toSessionCurrency),
        )
    }

    private fun activePromoWholesale(prices: Prices): FaireMoney? {
        return prices.promoWholesale?.takeIf { it.isPositiveAmount() }
    }

    private fun activeDisplayPromo(
        option: OptionInput,
        prices: Prices,
        toSessionCurrency: (FaireMoney) -> FaireMoney,
    ): DisplayPromo? {
        val promoWholesale = activePromoWholesale(prices) ?: return null
        val convertedPromoWholesale = toSessionCurrency(promoWholesale)
        if (!convertedPromoWholesale.isPositiveAmount()) {
            return null
        }
        return DisplayPromo(
            promoWholesale = promoWholesale,
            perUnitPromo = toPerUnitConverted(
                option = option,
                cartItemPrice = promoWholesale,
                convertedCartItemPrice = convertedPromoWholesale,
                toSessionCurrency = toSessionCurrency,
            ),
            discountBps = prices.discountBps,
        )
    }

    private fun displayPerUnitRetail(
        pricedOption: PricedOption,
        toSessionCurrency: (FaireMoney) -> FaireMoney,
    ): ConvertedMoney? {
        val retail = pricedOption.prices.retail?.takeIf { it.isPositiveAmount() } ?: return null
        val convertedRetail = toSessionCurrency(retail)
        if (!convertedRetail.isPositiveAmount()) {
            return null
        }
        return toPerUnitConverted(
            option = pricedOption.option,
            cartItemPrice = retail,
            convertedCartItemPrice = convertedRetail,
            toSessionCurrency = toSessionCurrency,
        )
    }

    private fun toPerUnitConverted(
        option: OptionInput,
        cartItemPrice: FaireMoney,
        convertedCartItemPrice: FaireMoney,
        toSessionCurrency: (FaireMoney) -> FaireMoney,
    ): ConvertedMoney {
        val perUnitPrice = perUnit(option, cartItemPrice)
        val convertedPerUnitPrice = if (perUnitPrice == cartItemPrice) {
            convertedCartItemPrice
        } else {
            toSessionCurrency(perUnitPrice)
        }
        return ConvertedMoney(native = perUnitPrice, converted = convertedPerUnitPrice)
    }

    private fun paidWholesale(prices: Prices): FaireMoney {
        return activePromoWholesale(prices) ?: prices.listWholesale
    }

    private fun perUnit(option: OptionInput, money: FaireMoney): FaireMoney {
        if (option.unitCountPerCartItem == 1L) {
            return money
        }
        return money.divide(option.unitCountPerCartItem, RoundingMode.HALF_UP)
    }

    private fun moneyRange(values: List<ConvertedMoney>): MoneyRange? {
        if (values.isEmpty()) {
            return null
        }
        val sharesOneCurrency = values.mapTo(mutableSetOf()) { it.native.currency }.size == 1
        val lower = values.minBy { (if (sharesOneCurrency) it.native else it.converted).amountCents ?: 0L }.converted
        val upper = values.maxBy { (if (sharesOneCurrency) it.native else it.converted).amountCents ?: 0L }.converted
        return MoneyRange(lowerBound = lower, upperBound = upper)
    }

    private fun minimumOrder(pool: List<PricedOption>, toSessionCurrency: (FaireMoney) -> FaireMoney): MinimumOrder {
        val minimums = pool.map { pricedOption ->
            val paidWholesale = pricedOption.displayPromo?.promoWholesale ?: pricedOption.prices.listWholesale
            MinimumOrderCandidate(
                units = pricedOption.option.minCartItems * pricedOption.option.unitCountPerCartItem,
                amount = paidWholesale.copy(
                    amountCents = (paidWholesale.amountCents ?: 0L) * pricedOption.option.minCartItems,
                ),
            )
        }
        val units = minimums.minOf { it.units }
        val amount = moneyRange(
            minimums.mapNotNull { candidate ->
                if (candidate.units != units) return@mapNotNull null
                val converted = toSessionCurrency(candidate.amount)
                if (converted.isPositiveAmount()) ConvertedMoney(native = candidate.amount, converted = converted) else null
            },
        )?.lowerBound
        return MinimumOrder(units = units, amount = amount)
    }

    private data class ConvertedMoney(
        val native: FaireMoney,
        val converted: FaireMoney,
    )

    private data class DisplayPromo(
        val promoWholesale: FaireMoney,
        val perUnitPromo: ConvertedMoney,
        val discountBps: Long?,
    )

    private data class PricedOption(
        val option: OptionInput,
        val prices: Prices,
        val perUnitListWholesale: ConvertedMoney,
        val displayPromo: DisplayPromo?,
    )

    private data class MinimumOrderCandidate(
        val units: Long,
        val amount: FaireMoney,
    )

    private data class MinimumOrder(
        val units: Long,
        val amount: FaireMoney?,
    )

    data class OptionInput(
        val purchasable: Boolean,
        val inStock: Boolean,
        val unitCountPerCartItem: Long,
        val minCartItems: Long,
        val prices: Prices?,
    )

    data class Prices(
        val optionWholesale: FaireMoney,
        val listWholesale: FaireMoney,
        val promoWholesale: FaireMoney?,
        val retail: FaireMoney?,
        val discountBps: Long?,
    )

    data class PriceRanges(
        val wholesalePriceRange: MoneyRange,
        val wholesalePromoPriceRange: MoneyRange?,
        val inStockWholesalePriceRange: MoneyRange?,
        val inStockWholesalePromoPriceRange: MoneyRange?,
        val discountBps: Long?,
        val retailPriceRange: MoneyRange?,
        val estimatedMarginBpsRange: Int64Range?,
        val minOrderableUnits: Long,
        val minOrderableAmount: FaireMoney?,
    )
}
