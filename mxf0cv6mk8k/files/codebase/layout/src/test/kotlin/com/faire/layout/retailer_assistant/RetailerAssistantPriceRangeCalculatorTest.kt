package com.faire.layout.retailer_assistant

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.retailer_assistant.RetailerAssistantPriceRangeCalculator.OptionInput
import com.faire.layout.retailer_assistant.RetailerAssistantPriceRangeCalculator.PriceRanges
import com.faire.layout.retailer_assistant.RetailerAssistantPriceRangeCalculator.Prices
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Int64Range
import com.faire.proto.data.MoneyRange
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.math.BigDecimal
import java.math.RoundingMode

private const val USD = "USD"
private const val CAD = "CAD"
private const val EUR = "EUR"
private val EUR_TO_USD = BigDecimal("1.0833")

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantPriceRangeCalculatorTest {
    @Test
    fun `prices only purchasable options when any option is purchasable`() {
        val ranges = calculate(
            listOf(
                option(listWholesaleCents = 1000),
                option(listWholesaleCents = 500, purchasable = false),
            ),
        )

        assertThat(ranges.wholesalePriceRange).isEqualTo(usdRange(1000, 1000))
    }

    @Test
    fun `falls back to every option when none is purchasable`() {
        val ranges = calculate(
            listOf(
                option(listWholesaleCents = 1000, purchasable = false),
                option(listWholesaleCents = 2000, purchasable = false),
            ),
        )

        assertThat(ranges.wholesalePriceRange).isEqualTo(usdRange(1000, 2000))
    }

    @Test
    fun `excludes options without a positive wholesale price`() {
        val ranges = calculate(
            listOf(
                option(listWholesaleCents = 1000),
                option(listWholesaleCents = 300, optionWholesaleCents = 0),
                OptionInput(purchasable = true, inStock = true, unitCountPerCartItem = 1, minCartItems = 1, prices = null),
            ),
        )

        assertThat(ranges.wholesalePriceRange).isEqualTo(usdRange(1000, 1000))
    }

    @ParameterizedTest(name = "wholesaleCents={0}")
    @ValueSource(longs = [0L, -1L])
    fun `returns no ranges when no option has a positive wholesale price`(wholesaleCents: Long) {
        val ranges = RetailerAssistantPriceRangeCalculator.calculate(
            listOf(option(listWholesaleCents = wholesaleCents, optionWholesaleCents = wholesaleCents)),
            toSessionCurrency = ::toUsd,
        )

        assertThat(ranges).isNull()
    }

    @Test
    fun `bounds are per unit and rounded half up`() {
        val ranges = calculate(
            listOf(
                option(listWholesaleCents = 1001, unitCountPerCartItem = 2),
                option(listWholesaleCents = 999, unitCountPerCartItem = 2),
            ),
        )

        assertThat(ranges.wholesalePriceRange).isEqualTo(usdRange(500, 501))
    }

    @Test
    fun `prepack per unit bounds divide in the native currency before conversion`() {
        val ranges = calculate(listOf(option(listWholesaleCents = 1003, unitCountPerCartItem = 6, currency = CAD)))

        assertThat(ranges.wholesalePriceRange).isEqualTo(usdRange(83, 83))
    }

    @Test
    fun `margin uses native prices while the bounds convert at a non unit rate`() {
        val ranges = RetailerAssistantPriceRangeCalculator.calculate(
            listOf(option(listWholesaleCents = 150, retailCents = 300, currency = EUR)),
            toSessionCurrency = ::eurToUsd,
        )!!

        with(ranges) {
            assertThat(wholesalePriceRange).isEqualTo(usdRange(162, 162))
            assertThat(retailPriceRange).isEqualTo(usdRange(325, 325))
            assertThat(estimatedMarginBpsRange).isEqualTo(Int64Range(lowerBound = 5000, upperBound = 5000))
        }
    }

    @Test
    fun `a single currency picks bounds natively and then converts them`() {
        val ranges = calculate(
            listOf(
                option(listWholesaleCents = 1000, currency = CAD),
                option(listWholesaleCents = 3000, currency = CAD),
            ),
        )

        assertThat(ranges.wholesalePriceRange).isEqualTo(usdRange(500, 1500))
    }

    @Test
    fun `mixed currencies convert before comparing`() {
        val ranges = calculate(
            listOf(
                option(listWholesaleCents = 1000, currency = USD),
                option(listWholesaleCents = 1800, currency = CAD),
            ),
        )

        assertThat(ranges.wholesalePriceRange).isEqualTo(usdRange(900, 1000))
    }

    @Test
    fun `sets the promo range and discount only from options with an active promo`() {
        val ranges = calculate(
            listOf(
                option(listWholesaleCents = 1000, promoWholesaleCents = 800, discountBps = 2000),
                option(listWholesaleCents = 1200),
            ),
        )

        with(ranges) {
            assertThat(wholesalePriceRange).isEqualTo(usdRange(1000, 1200))
            assertThat(wholesalePromoPriceRange).isEqualTo(usdRange(800, 800))
            assertThat(discountBps).isEqualTo(2000)
        }
    }

    @Test
    fun `leaves product discount unset when promoted options disagree on discount bps`() {
        val ranges = calculate(
            listOf(
                option(listWholesaleCents = 1000, promoWholesaleCents = 800, discountBps = 2000),
                option(listWholesaleCents = 1000, promoWholesaleCents = 750, discountBps = 2500),
            ),
        )

        with(ranges) {
            assertThat(wholesalePromoPriceRange).isEqualTo(usdRange(750, 800))
            assertThat(discountBps).isNull()
        }
    }

    @Test
    fun `leaves product discount unset when a promoted option has no discount bps`() {
        val ranges = calculate(
            listOf(
                option(listWholesaleCents = 1000, promoWholesaleCents = 800, discountBps = 2000),
                option(listWholesaleCents = 1000, promoWholesaleCents = 750),
            ),
        )

        with(ranges) {
            assertThat(wholesalePromoPriceRange).isEqualTo(usdRange(750, 800))
            assertThat(discountBps).isNull()
        }
    }

    @Test
    fun `leaves the promo range and discount unset without an active promo`() {
        val ranges = calculate(listOf(option(listWholesaleCents = 1000)))

        with(ranges) {
            assertThat(wholesalePromoPriceRange).isNull()
            assertThat(discountBps).isNull()
        }
    }

    @Test
    fun `retail and margin ranges cover only options with a positive retail price`() {
        val ranges = calculate(
            listOf(
                option(listWholesaleCents = 1000, retailCents = 2000),
                option(listWholesaleCents = 500, retailCents = 0),
                option(listWholesaleCents = 700, retailCents = null),
            ),
        )

        with(ranges) {
            assertThat(retailPriceRange).isEqualTo(usdRange(2000, 2000))
            assertThat(estimatedMarginBpsRange).isEqualTo(Int64Range(lowerBound = 5000, upperBound = 5000))
        }
    }

    @Test
    fun `margin uses the promo price and rounds half up`() {
        val ranges = calculate(
            listOf(
                option(listWholesaleCents = 1500, promoWholesaleCents = 1000, retailCents = 3000),
                option(listWholesaleCents = 1000, retailCents = 4000),
            ),
        )

        assertThat(ranges.estimatedMarginBpsRange).isEqualTo(Int64Range(lowerBound = 6667, upperBound = 7500))
    }

    @Test
    fun `margin is unset when the retail currency differs from the paid wholesale currency`() {
        val prices = Prices(
            optionWholesale = money(1000, USD),
            listWholesale = money(1000, USD),
            promoWholesale = null,
            retail = money(2000, CAD),
            discountBps = null,
        )
        val ranges = calculate(
            listOf(
                OptionInput(purchasable = true, inStock = true, unitCountPerCartItem = 1, minCartItems = 1, prices = prices),
            ),
        )

        with(ranges) {
            assertThat(RetailerAssistantPriceRangeCalculator.estimatedMarginBps(prices)).isNull()
            assertThat(retailPriceRange).isEqualTo(usdRange(1000, 1000))
            assertThat(estimatedMarginBpsRange).isNull()
        }
    }

    @Test
    fun `min orderable units is the fewest units any option can be ordered in`() {
        val ranges = calculate(
            listOf(
                option(listWholesaleCents = 500, minCartItems = 6),
                option(listWholesaleCents = 1200, minCartItems = 2, unitCountPerCartItem = 4),
                option(listWholesaleCents = 100, minCartItems = 1, unitCountPerCartItem = 12),
            ),
        )

        assertThat(ranges.minOrderableUnits).isEqualTo(6)
    }

    @Test
    fun `min orderable amount is the cheapest paid order among options that reach min orderable units`() {
        val ranges = calculate(
            listOf(
                option(listWholesaleCents = 500, minCartItems = 6),
                option(listWholesaleCents = 1200, promoWholesaleCents = 400, minCartItems = 2, unitCountPerCartItem = 3),
                option(listWholesaleCents = 10, minCartItems = 1, unitCountPerCartItem = 12),
            ),
        )

        with(ranges) {
            assertThat(minOrderableUnits).isEqualTo(6)
            assertThat(minOrderableAmount).isEqualTo(money(800, USD))
        }
    }

    @Test
    fun `min orderable amount is converted to the session currency`() {
        val ranges = calculate(listOf(option(listWholesaleCents = 1000, minCartItems = 3, currency = CAD)))

        with(ranges) {
            assertThat(minOrderableUnits).isEqualTo(3)
            assertThat(minOrderableAmount).isEqualTo(money(1500, USD))
        }
    }

    @ParameterizedTest(name = "promoWholesaleCents={0}")
    @ValueSource(longs = [0L, -1L])
    fun `treats a non positive promo wholesale price as inactive and falls back to list wholesale`(
        promoWholesaleCents: Long,
    ) {
        val fullDiscountOption = option(
            listWholesaleCents = 1000,
            promoWholesaleCents = promoWholesaleCents,
            retailCents = 2000,
            discountBps = 10_000,
            minCartItems = 2,
        )

        val ranges = calculate(listOf(fullDiscountOption))

        with(ranges) {
            assertThat(wholesalePriceRange).isEqualTo(usdRange(1000, 1000))
            assertThat(wholesalePromoPriceRange).isNull()
            assertThat(discountBps).isNull()
            assertThat(estimatedMarginBpsRange).isEqualTo(Int64Range(lowerBound = 5000, upperBound = 5000))
            assertThat(minOrderableUnits).isEqualTo(2)
            assertThat(minOrderableAmount).isEqualTo(money(2000, USD))
        }
        assertThat(RetailerAssistantPriceRangeCalculator.estimatedMarginBps(fullDiscountOption.prices!!))
            .isEqualTo(5000)
    }

    @Test
    fun `combines a zero promo option with a positive promo option using list fallback for the zero promo option`() {
        val ranges = calculate(
            listOf(
                option(
                    listWholesaleCents = 700,
                    promoWholesaleCents = 0,
                    retailCents = 2000,
                    discountBps = 10_000,
                ),
                option(
                    listWholesaleCents = 1000,
                    promoWholesaleCents = 800,
                    retailCents = 2000,
                    discountBps = 2_000,
                ),
            ),
        )

        with(ranges) {
            assertThat(wholesalePriceRange).isEqualTo(usdRange(700, 1000))
            assertThat(wholesalePromoPriceRange).isEqualTo(usdRange(800, 800))
            assertThat(discountBps).isEqualTo(2_000)
            assertThat(estimatedMarginBpsRange).isEqualTo(Int64Range(lowerBound = 6000, upperBound = 6500))
            assertThat(minOrderableUnits).isEqualTo(1)
            assertThat(minOrderableAmount).isEqualTo(money(700, USD))
        }
    }

    @ParameterizedTest(name = "optionWholesaleCents={0}")
    @ValueSource(longs = [0L, -1L])
    fun `omits estimated margin when option wholesale price is not positive`(optionWholesaleCents: Long) {
        val nonPositiveOption = Prices(
            optionWholesale = money(optionWholesaleCents, USD),
            listWholesale = money(optionWholesaleCents, USD),
            promoWholesale = null,
            retail = money(2000, USD),
            discountBps = null,
        )
        val nonPositiveOptionWithSurcharge = nonPositiveOption.copy(listWholesale = money(200, USD))

        assertThat(RetailerAssistantPriceRangeCalculator.estimatedMarginBps(nonPositiveOption)).isNull()
        assertThat(RetailerAssistantPriceRangeCalculator.estimatedMarginBps(nonPositiveOptionWithSurcharge)).isNull()
    }

    @ParameterizedTest(name = "listWholesaleCents={0}")
    @ValueSource(longs = [0L, -100L])
    fun `omits estimated margin when list wholesale price is not positive despite a positive option wholesale`(
        listWholesaleCents: Long,
    ) {
        val prices = Prices(
            optionWholesale = money(1000, USD),
            listWholesale = money(listWholesaleCents, USD),
            promoWholesale = null,
            retail = money(2000, USD),
            discountBps = null,
        )

        assertThat(RetailerAssistantPriceRangeCalculator.estimatedMarginBps(prices)).isNull()
    }

    @Test
    fun `returns no ranges when every converted wholesale price rounds to zero`() {
        val ranges = RetailerAssistantPriceRangeCalculator.calculate(
            listOf(option(listWholesaleCents = 1, currency = CAD)),
            toSessionCurrency = ::toUsd,
        )

        assertThat(ranges).isNull()
    }

    @Test
    fun `omits promo range and falls back to list wholesale for minimum order when converted promo rounds to zero`() {
        val ranges = calculate(
            listOf(
                option(
                    listWholesaleCents = 2,
                    promoWholesaleCents = 1,
                    retailCents = 4,
                    discountBps = 5000,
                    currency = CAD,
                ),
            ),
        )

        with(ranges) {
            assertThat(wholesalePriceRange).isEqualTo(usdRange(1, 1))
            assertThat(wholesalePromoPriceRange).isNull()
            assertThat(discountBps).isNull()
            assertThat(retailPriceRange).isEqualTo(usdRange(2, 2))
            assertThat(estimatedMarginBpsRange).isEqualTo(Int64Range(lowerBound = 7500, upperBound = 7500))
            assertThat(minOrderableUnits).isEqualTo(1)
            assertThat(minOrderableAmount).isEqualTo(money(1, USD))
        }
    }

    @Test
    fun `omits retail price range when converted retail price rounds to zero`() {
        val ranges = calculate(listOf(option(listWholesaleCents = 2, retailCents = 1, currency = CAD)))

        with(ranges) {
            assertThat(wholesalePriceRange).isEqualTo(usdRange(1, 1))
            assertThat(retailPriceRange).isNull()
        }
    }

    @Test
    fun `preserves ranges and minimum order for a bulk prepack whose per unit wholesale rounds to zero`() {
        val ranges = calculate(
            listOf(
                option(
                    listWholesaleCents = 200,
                    retailCents = 500,
                    unitCountPerCartItem = 500,
                    minCartItems = 1,
                ),
            ),
        )

        with(ranges) {
            assertThat(wholesalePriceRange).isEqualTo(usdRange(0, 0))
            assertThat(retailPriceRange).isEqualTo(usdRange(1, 1))
            assertThat(estimatedMarginBpsRange).isEqualTo(Int64Range(lowerBound = 6000, upperBound = 6000))
            assertThat(minOrderableUnits).isEqualTo(500)
            assertThat(minOrderableAmount).isEqualTo(money(200, USD))
        }
    }

    @Test
    fun `preserves active promo and minimum order for a bulk prepack whose per unit promo rounds to zero`() {
        val ranges = calculate(
            listOf(
                option(
                    listWholesaleCents = 300,
                    promoWholesaleCents = 210,
                    retailCents = 200,
                    discountBps = 3000,
                    unitCountPerCartItem = 500,
                    minCartItems = 1,
                ),
            ),
        )

        with(ranges) {
            assertThat(wholesalePriceRange).isEqualTo(usdRange(1, 1))
            assertThat(wholesalePromoPriceRange).isEqualTo(usdRange(0, 0))
            assertThat(retailPriceRange).isEqualTo(usdRange(0, 0))
            assertThat(discountBps).isEqualTo(3000)
            assertThat(minOrderableUnits).isEqualTo(500)
            assertThat(minOrderableAmount).isEqualTo(money(210, USD))
        }
    }

    @ParameterizedTest(name = "listWholesaleCents={0}")
    @ValueSource(longs = [0L, -1L])
    fun `excludes options whose list wholesale price is not positive`(listWholesaleCents: Long) {
        val ranges = RetailerAssistantPriceRangeCalculator.calculate(
            listOf(option(listWholesaleCents = listWholesaleCents, optionWholesaleCents = 1000)),
            toSessionCurrency = ::toUsd,
        )

        assertThat(ranges).isNull()
    }

    @Test
    fun `excludes out-of-stock options from in-stock ranges while keeping overall ranges unchanged`() {
        val ranges = calculate(
            listOf(
                option(listWholesaleCents = 500, promoWholesaleCents = 400, discountBps = 2000, inStock = false),
                option(listWholesaleCents = 1000, promoWholesaleCents = 800, discountBps = 2000, inStock = true),
                option(listWholesaleCents = 1200, promoWholesaleCents = 960, discountBps = 2000, inStock = true),
            ),
        )

        with(ranges) {
            assertThat(wholesalePriceRange).isEqualTo(usdRange(500, 1200))
            assertThat(wholesalePromoPriceRange).isEqualTo(usdRange(400, 960))
            assertThat(inStockWholesalePriceRange).isEqualTo(usdRange(1000, 1200))
            assertThat(inStockWholesalePromoPriceRange).isEqualTo(usdRange(800, 960))
        }
    }

    @Test
    fun `omits in-stock ranges when all options are out of stock`() {
        val ranges = calculate(
            listOf(
                option(listWholesaleCents = 500, promoWholesaleCents = 400, discountBps = 2000, inStock = false),
                option(listWholesaleCents = 1000, promoWholesaleCents = 800, discountBps = 2000, inStock = false),
            ),
        )

        with(ranges) {
            assertThat(wholesalePriceRange).isEqualTo(usdRange(500, 1000))
            assertThat(wholesalePromoPriceRange).isEqualTo(usdRange(400, 800))
            assertThat(inStockWholesalePriceRange).isNull()
            assertThat(inStockWholesalePromoPriceRange).isNull()
        }
    }

    @Test
    fun `omits in-stock promo range when only out-of-stock options have a qualifying promo`() {
        val ranges = calculate(
            listOf(
                option(listWholesaleCents = 500, promoWholesaleCents = 400, discountBps = 2000, inStock = false),
                option(listWholesaleCents = 1000, promoWholesaleCents = 0, discountBps = 10_000, inStock = true),
            ),
        )

        with(ranges) {
            assertThat(wholesalePriceRange).isEqualTo(usdRange(500, 1000))
            assertThat(wholesalePromoPriceRange).isEqualTo(usdRange(400, 400))
            assertThat(inStockWholesalePriceRange).isEqualTo(usdRange(1000, 1000))
            assertThat(inStockWholesalePromoPriceRange).isNull()
        }
    }

    private fun calculate(options: List<OptionInput>): PriceRanges {
        return RetailerAssistantPriceRangeCalculator.calculate(options, toSessionCurrency = ::toUsd)!!
    }

    private fun option(
        listWholesaleCents: Long,
        optionWholesaleCents: Long = listWholesaleCents,
        promoWholesaleCents: Long? = null,
        retailCents: Long? = null,
        discountBps: Long? = null,
        currency: String = USD,
        purchasable: Boolean = true,
        inStock: Boolean = purchasable,
        unitCountPerCartItem: Long = 1,
        minCartItems: Long = 1,
    ): OptionInput {
        return OptionInput(
            purchasable = purchasable,
            inStock = inStock,
            unitCountPerCartItem = unitCountPerCartItem,
            minCartItems = minCartItems,
            prices = Prices(
                optionWholesale = money(optionWholesaleCents, currency),
                listWholesale = money(listWholesaleCents, currency),
                promoWholesale = promoWholesaleCents?.let { money(it, currency) },
                retail = retailCents?.let { money(it, currency) },
                discountBps = discountBps,
            ),
        )
    }

    private fun toUsd(money: FaireMoney): FaireMoney {
        return if (money.currency == CAD) money(money.amountCents!! / 2, USD) else money
    }

    private fun eurToUsd(money: FaireMoney): FaireMoney {
        val cents = BigDecimal(money.amountCents!!).multiply(EUR_TO_USD).setScale(0, RoundingMode.HALF_UP)
        return money(cents.longValueExact(), USD)
    }

    private fun money(amountCents: Long, currency: String): FaireMoney {
        return FaireMoney(amountCents = amountCents, currency = currency)
    }

    private fun usdRange(lowerCents: Long, upperCents: Long): MoneyRange {
        return MoneyRange(lowerBound = money(lowerCents, USD), upperBound = money(upperCents, USD))
    }
}
