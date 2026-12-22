package com.faire.carts.migrating

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat.LONG_DATE_WITH_YEAR
import com.faire.localization.StringTranslator
import com.faire.proto.data.FaireMoney
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val NOW = DateTime(2026, 3, 1, 0, 0, DateTimeZone.UTC)
private const val FORMATTED_DATE = "March 1, 2026"

/**
 * [StringTranslator.get] is stubbed to echo back the resolved key and `, `-joined format args
 * (e.g. `"some.key|arg1, arg2"`), so each test asserts the exact (key, args) pair used.
 *
 * [DateFormatter.format] is stubbed for the clock's exact instant rather than `any()`, so a
 * regression that stopped reading the clock — or read a stale value — finds no matching stub
 * and fails rather than silently passing.
 */
@TagProductArea(ProductArea.CART)
internal class CurrencyConversionDisclaimerBuilderTest {

    private val clock = TestClock(NOW)
    private val dateFormatter = mockk<DateFormatter>()
    private val stringTranslator = mockk<StringTranslator>()

    private lateinit var builder: CurrencyConversionDisclaimerBuilder

    @BeforeEach
    fun setup() {
        builder = CurrencyConversionDisclaimerBuilder(
            clock = clock,
            dateFormatter = dateFormatter,
            stringTranslator = stringTranslator,
        )

        every { dateFormatter.format(NOW, LONG_DATE_WITH_YEAR) } returns FORMATTED_DATE
        every { stringTranslator.get(any<String>(), *anyVararg()) } answers {
            val key = firstArg<String>()
            val args = secondArg<Array<*>>()
            if (args.isEmpty()) key else "$key|${args.joinToString()}"
        }
    }

    @Test
    fun `returns disclaimer when displaying CAD for a USD retailer`() {
        val disclaimer = builder.buildDisclaimer(
            displayCurrency = CurrencyUnit.CAD,
            retailerCurrency = CurrencyUnit.USD,
            totalMoney = usd(150_00L),
        )

        assertThat(disclaimer).isEqualTo("checkout.cad_disclaimer|$FORMATTED_DATE, 150")
    }

    @Test
    fun `renders a whole-dollar total without cents`() {
        val disclaimer = builder.buildDisclaimer(
            displayCurrency = CurrencyUnit.CAD,
            retailerCurrency = CurrencyUnit.USD,
            totalMoney = usd(2_00L),
        )

        assertThat(disclaimer).isEqualTo("checkout.cad_disclaimer|$FORMATTED_DATE, 2")
    }

    @Test
    fun `renders a fractional total with two decimal places`() {
        val disclaimer = builder.buildDisclaimer(
            displayCurrency = CurrencyUnit.CAD,
            retailerCurrency = CurrencyUnit.USD,
            totalMoney = usd(150_49L),
        )

        assertThat(disclaimer).isEqualTo("checkout.cad_disclaimer|$FORMATTED_DATE, 150.49")
    }

    @Test
    fun `returns null when the display currency is not CAD`() {
        val disclaimer = builder.buildDisclaimer(
            displayCurrency = CurrencyUnit.USD,
            retailerCurrency = CurrencyUnit.USD,
            totalMoney = usd(150_00L),
        )

        assertThat(disclaimer).isNull()
    }

    @Test
    fun `returns null when the retailer currency is not USD`() {
        val disclaimer = builder.buildDisclaimer(
            displayCurrency = CurrencyUnit.CAD,
            retailerCurrency = CurrencyUnit.CAD,
            totalMoney = usd(150_00L),
        )

        assertThat(disclaimer).isNull()
    }

    private fun usd(amountCents: Long): FaireMoney {
        return FaireMoney(amountCents, CurrencyUnit.USD.code)
    }
}
