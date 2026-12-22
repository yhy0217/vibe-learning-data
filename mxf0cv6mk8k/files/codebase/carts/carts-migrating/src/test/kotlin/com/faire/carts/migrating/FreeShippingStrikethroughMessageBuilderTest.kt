package com.faire.carts.migrating

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.proto.data.FaireMoney
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * [StringTranslator.get] is stubbed to echo back the resolved key and `, `-joined format args
 * (e.g. `"some.key|arg1, arg2"`), so each test asserts the exact (key, args) pair used.
 */
@TagProductArea(ProductArea.CART)
internal class FreeShippingStrikethroughMessageBuilderTest {

    private val moneyFormatter = mockk<MoneyFormatter>()
    private val stringTranslator = mockk<StringTranslator>()

    private lateinit var builder: FreeShippingStrikethroughMessageBuilder

    @BeforeEach
    fun setup() {
        builder = FreeShippingStrikethroughMessageBuilder(
            moneyFormatter = moneyFormatter,
            stringTranslator = stringTranslator,
        )

        every { moneyFormatter.format(any()) } answers {
            val money = firstArg<FaireMoney>()
            "${money.amountCents} ${money.currency}"
        }
        every { stringTranslator.get(any<String>(), *anyVararg()) } answers {
            val key = firstArg<String>()
            val args = secondArg<Array<*>>()
            if (args.isEmpty()) key else "$key|${args.joinToString()}"
        }
    }

    @Test
    fun `strikes through a non-zero shipping cost`() {
        val message = builder.strikethroughShippingCostForFreeShippingMessage(
            shippingCost = usd(12_50L),
            displayCurrency = CurrencyUnit.USD,
        )

        assertThat(message)
            .isEqualTo("checkout_line_items.strikethrough_estimated_shipping_cost_for_free_shipping|1250 USD, 0 USD")
    }

    @Test
    fun `falls back to the TBD message when there is no shipping cost`() {
        val message = builder.strikethroughShippingCostForFreeShippingMessage(
            shippingCost = null,
            displayCurrency = CurrencyUnit.USD,
        )

        assertThat(message).isEqualTo("checkout_line_items.strikethrough_tbd_for_free_shipping|0 USD")
    }

    @Test
    fun `falls back to the TBD message when the shipping cost is zero`() {
        val message = builder.strikethroughShippingCostForFreeShippingMessage(
            shippingCost = usd(0L),
            displayCurrency = CurrencyUnit.USD,
        )

        assertThat(message).isEqualTo("checkout_line_items.strikethrough_tbd_for_free_shipping|0 USD")
    }

    @Test
    fun `formats the zero-fee amount in the display currency`() {
        val message = builder.strikethroughShippingCostForFreeShippingMessage(
            shippingCost = null,
            displayCurrency = CurrencyUnit.CAD,
        )

        assertThat(message).isEqualTo("checkout_line_items.strikethrough_tbd_for_free_shipping|0 CAD")
    }

    private fun usd(amountCents: Long): FaireMoney {
        return FaireMoney(amountCents, CurrencyUnit.USD.code)
    }
}
