package com.faire.layout.exclusivity

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.exclusivity_agreement.CommitmentSpendOrderAmount
import com.faire.layout.persistence.BrandOrderCurrencyConversionRateRow
import com.faire.layout.persistence.ExclusivityCommitmentSpendBrandOrderRow
import com.faire.money.FakeMoneyChanger
import com.faire.money.MoneyChanger
import com.faire.money.MoneyChangerConversionRateRetriever
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.BrandOrder.ConversionRate.Event.CREATED
import com.faire.proto.data.BrandOrder.ConversionRate.Event.CREATED_RETAILER_TO_FAIRE
import com.faire.proto.data.BrandOrder.ConversionRate.Event.PAID
import com.faire.proto.data.BrandOrder.ConversionRate.Event.SHIPPED
import com.faire.proto.data.CurrencyConversionRate
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test

private val WINDOW_START = DateTime(2026, 1, 1, 0, 0, DateTimeZone.UTC)
private val WINDOW_END = DateTime(2026, 12, 31, 0, 0, DateTimeZone.UTC)
private val ORDER_CREATED_AT = DateTime(2026, 6, 1, 0, 0, DateTimeZone.UTC)

@TagProductArea(ProductArea.EXCLUSIVITY)
internal class LayoutCommitmentSpendOrderResolverTest {
    private val moneyChanger = FakeMoneyChanger()
    private val resolver = LayoutCommitmentSpendOrderResolver(
        conversionRateRetriever = MoneyChangerConversionRateRetriever(),
        moneyChanger = moneyChanger,
    )

    @Test
    fun `subtracts the order's brand-funded order-level discounts from the item total`() {
        val amount = resolver.resolveOrderAmount(
            order = orderRow(itemsTotalMinor = 100_00L, brandFundedDiscountsMinor = 10_00L, retailerCurrency = USD),
            conversionRates = listOf(),
            brandCurrency = USD,
        )

        assertThat(amount).isEqualTo(
            CommitmentSpendOrderAmount(
                amountInRetailerCurrency = moneyOf(90_00L, USD),
                retailerToBrandCurrencyRate = rate(from = USD, to = USD, rate = 1.0),
            ),
        )
    }

    @Test
    fun `caps the brand-funded order-level discounts at the item total`() {
        val amount = resolver.resolveOrderAmount(
            order = orderRow(itemsTotalMinor = 10_00L, brandFundedDiscountsMinor = 15_00L, retailerCurrency = USD),
            conversionRates = listOf(),
            brandCurrency = USD,
        )

        assertThat(amount?.amountInRetailerCurrency).isEqualTo(moneyOf(0L, USD))
    }

    @Test
    fun `converts with the stored rate of the earliest creation event that matches the currency pair`() {
        val order = orderRow(itemsTotalMinor = 50_00L, retailerCurrency = EUR)

        val amount = resolver.resolveOrderAmount(
            order = order,
            conversionRates = listOf(
                rateRow(order, CREATED_RETAILER_TO_FAIRE, from = EUR, to = USD, rate = 1.6),
                rateRow(order, CREATED, from = USD, to = EUR, rate = 0.5),
            ),
            brandCurrency = USD,
        )

        assertThat(amount).isEqualTo(
            CommitmentSpendOrderAmount(
                amountInRetailerCurrency = moneyOf(50_00L, EUR),
                retailerToBrandCurrencyRate = rate(from = EUR, to = USD, rate = 2.0),
            ),
        )
    }

    @Test
    fun `falls back to the saved rate at the order's creation when no creation-event rate is stored`() {
        val order = orderRow(itemsTotalMinor = 50_00L, retailerCurrency = EUR)
        moneyChanger.conversionRateRetriever.configureHistoricRate(
            date = ORDER_CREATED_AT,
            fromCurrency = USD,
            toCurrency = EUR,
            rate = 0.5,
        )

        val amount = resolver.resolveOrderAmount(
            order = order,
            conversionRates = listOf(
                rateRow(order, SHIPPED, from = USD, to = EUR, rate = 0.25),
                rateRow(order, PAID, from = USD, to = EUR, rate = 0.25),
            ),
            brandCurrency = USD,
        )

        assertThat(amount?.retailerToBrandCurrencyRate).isEqualTo(rate(from = EUR, to = USD, rate = 2.0))
    }

    @Test
    fun `falls back to the saved rate at creation when the brand has since changed currency`() {
        val order = orderRow(itemsTotalMinor = 50_00L, retailerCurrency = EUR)
        moneyChanger.conversionRateRetriever.configureHistoricRate(
            date = ORDER_CREATED_AT,
            fromCurrency = USD,
            toCurrency = EUR,
            rate = 0.5,
        )

        val amount = resolver.resolveOrderAmount(
            order = order,
            conversionRates = listOf(rateRow(order, CREATED, from = GBP, to = EUR, rate = 1.25)),
            brandCurrency = USD,
        )

        assertThat(amount?.retailerToBrandCurrencyRate).isEqualTo(rate(from = EUR, to = USD, rate = 2.0))
    }

    @Test
    fun `falls back to the live rate when no rate was saved at the order's creation`() {
        val stubMoneyChanger = mockk<MoneyChanger> {
            every { getHistoricalRate(USD, EUR, ORDER_CREATED_AT) } returns null
            every { getRate(USD, EUR) } returns rate(from = USD, to = EUR, rate = 0.25)
        }
        val resolver = LayoutCommitmentSpendOrderResolver(
            conversionRateRetriever = MoneyChangerConversionRateRetriever(),
            moneyChanger = stubMoneyChanger,
        )

        val amount = resolver.resolveOrderAmount(
            order = orderRow(itemsTotalMinor = 50_00L, retailerCurrency = EUR),
            conversionRates = listOf(),
            brandCurrency = USD,
        )

        assertThat(amount?.retailerToBrandCurrencyRate).isEqualTo(rate(from = EUR, to = USD, rate = 4.0))
    }

    @Test
    fun `is unknown when the item total has not been backfilled`() {
        val amount = resolver.resolveOrderAmount(
            order = orderRow(itemsTotalMinor = null, retailerCurrency = USD),
            conversionRates = listOf(),
            brandCurrency = USD,
        )

        assertThat(amount).isNull()
    }

    @Test
    fun `is unknown when the retailer currency has not been backfilled`() {
        val amount = resolver.resolveOrderAmount(
            order = orderRow(itemsTotalMinor = 10_00L, retailerCurrency = null),
            conversionRates = listOf(),
            brandCurrency = USD,
        )

        assertThat(amount).isNull()
    }

    @Test
    fun `is unknown when the brand-funded order-level discounts have not been backfilled`() {
        val amount = resolver.resolveOrderAmount(
            order = orderRow(itemsTotalMinor = 10_00L, brandFundedDiscountsMinor = null, retailerCurrency = USD),
            conversionRates = listOf(),
            brandCurrency = USD,
        )

        assertThat(amount).isNull()
    }

    @Test
    fun `dates a split order by its original's creation`() {
        val originalInWindow = Token.generate<BRAND_ORDER>()
        val originalBeforeWindow = Token.generate<BRAND_ORDER>()
        val unsplitOrder = orderRow(itemsTotalMinor = 10_00L, retailerCurrency = USD)
        val splitOfOriginalInWindow = orderRow(originalBrandOrderToken = originalInWindow)
        val splitAfterWindowOfOriginalInWindow = orderRow(
            originalBrandOrderToken = originalInWindow,
            sourceCreatedAt = WINDOW_END.plusDays(1),
        )
        val splitOfOriginalBeforeWindow = orderRow(originalBrandOrderToken = originalBeforeWindow)

        val selected = resolver.selectOrdersInWindow(
            candidates = listOf(
                unsplitOrder,
                splitOfOriginalInWindow,
                splitAfterWindowOfOriginalInWindow,
                splitOfOriginalBeforeWindow,
            ),
            originalCreatedAtByToken = mapOf(
                originalInWindow to WINDOW_START,
                originalBeforeWindow to WINDOW_START.minusMillis(1),
            ),
            startAt = WINDOW_START,
            endAt = WINDOW_END,
        )

        assertThat(selected).containsExactly(
            unsplitOrder,
            splitOfOriginalInWindow,
            splitAfterWindowOfOriginalInWindow,
        )
    }

    @Test
    fun `dates a split order by its own creation when its original has not been replicated`() {
        val splitCreatedInWindow = orderRow(originalBrandOrderToken = Token.generate())
        val splitCreatedAfterWindow = orderRow(
            originalBrandOrderToken = Token.generate(),
            sourceCreatedAt = WINDOW_END.plusMillis(1),
        )

        val selected = resolver.selectOrdersInWindow(
            candidates = listOf(splitCreatedInWindow, splitCreatedAfterWindow),
            originalCreatedAtByToken = mapOf(),
            startAt = WINDOW_START,
            endAt = WINDOW_END,
        )

        assertThat(selected).containsExactly(splitCreatedInWindow)
    }

    private fun orderRow(
        itemsTotalMinor: Long? = 10_00L,
        brandFundedDiscountsMinor: Long? = 0L,
        retailerCurrency: CurrencyUnit? = USD,
        originalBrandOrderToken: Token<BRAND_ORDER>? = null,
        sourceCreatedAt: DateTime = ORDER_CREATED_AT,
    ): ExclusivityCommitmentSpendBrandOrderRow {
        return ExclusivityCommitmentSpendBrandOrderRow(
            token = Token.generate(),
            sourceCreatedAt = sourceCreatedAt,
            retailerItemsTotalAfterItemLevelDiscountMinor = itemsTotalMinor,
            retailerBrandFundedOrderLevelDiscountsMinor = brandFundedDiscountsMinor,
            retailerCurrency = retailerCurrency,
            originalBrandOrderToken = originalBrandOrderToken,
        )
    }

    private fun rateRow(
        order: ExclusivityCommitmentSpendBrandOrderRow,
        event: BrandOrder.ConversionRate.Event,
        from: CurrencyUnit,
        to: CurrencyUnit,
        rate: Double,
    ): BrandOrderCurrencyConversionRateRow {
        return BrandOrderCurrencyConversionRateRow(
            brandOrderToken = order.token,
            event = event,
            fromCurrency = from,
            toCurrency = to,
            rate = rate,
        )
    }

    private fun rate(from: CurrencyUnit, to: CurrencyUnit, rate: Double): CurrencyConversionRate {
        return CurrencyConversionRate(fromCurrency = from.code, toCurrency = to.code, rate = rate)
    }
}
