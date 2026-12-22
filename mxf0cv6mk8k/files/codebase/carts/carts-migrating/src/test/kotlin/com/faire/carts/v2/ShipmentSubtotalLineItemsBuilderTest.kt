package com.faire.carts.v2

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.localization.MoneyFormatter
import com.faire.money.FakeMoneyChanger
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.LineItemStyle
import com.faire.proto.data.OrderSummaryLineItem
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

private const val MINIMUM_CENTS = 200_00L

@TagProductArea(ProductArea.CHECKOUT)
internal class ShipmentSubtotalLineItemsBuilderTest {
    private val moneyChanger = FakeMoneyChanger()
    private val moneyFormatter = mockk<MoneyFormatter> {
        every { format(any<FaireMoney>()) } answers { formatted(firstArg()) }
    }

    private val builder = ShipmentSubtotalLineItemsBuilder(
        stringTranslator = FakeEnglishStringTranslator(),
        moneyChanger = moneyChanger,
        moneyFormatter = moneyFormatter,
    )

    private val brandToken = Token.generate<BRAND>()
    private val currency = CurrencyUnit.USD

    @Test
    fun `emits a line for every shipment when all are under minimum`() {
        val lineItems = build(
            shipment(subtotalCents = 100_00L),
            shipment(subtotalCents = 50_00L),
        )

        assertThat(lineItems.map(::summary)).containsExactly(
            summary(name = "Shipment 1", amountCents = 100_00L),
            summary(name = "Shipment 2", amountCents = 50_00L),
        )
    }

    @Test
    fun `emits lines only for above-minimum shipments and keeps their original positions`() {
        val lineItems = build(
            shipment(subtotalCents = 150_00L),
            shipment(subtotalCents = 225_00L),
        )

        assertThat(lineItems.map(::summary)).containsExactly(
            summary(name = "Shipment 2", amountCents = 225_00L),
        )
    }

    @Test
    fun `emits a line for every shipment when all are above minimum`() {
        val lineItems = build(
            shipment(subtotalCents = 225_00L),
            shipment(subtotalCents = 250_00L),
        )

        assertThat(lineItems.map(::summary)).containsExactly(
            summary(name = "Shipment 1", amountCents = 225_00L),
            summary(name = "Shipment 2", amountCents = 250_00L),
        )
    }

    @Test
    fun `emits no lines for a single shipment`() {
        assertThat(build(shipment(subtotalCents = 225_00L))).isEmpty()
    }

    @Test
    fun `emits no lines when the brand has no shipments`() {
        val lineItems = builder.build(
            brandToken = brandToken,
            brandShipments = null,
            displayCurrency = currency,
        )

        assertThat(lineItems).isEmpty()
    }

    @Test
    fun `tags every line with the brand token and the shipment subtotal style`() {
        val lineItems = build(
            shipment(subtotalCents = 100_00L),
            shipment(subtotalCents = 50_00L),
        )

        assertThat(lineItems).allSatisfy { lineItem ->
            assertThat(lineItem.brandToken).isEqualTo(brandToken.id)
            assertThat(lineItem.style).isEqualTo(LineItemStyle.SHIPMENT_SUBTOTAL)
        }
    }

    @Test
    fun `converts shipment subtotals to the display currency`() {
        val lineItems = builder.build(
            brandToken = brandToken,
            brandShipments = shipments(
                shipment(subtotalCents = 100_00L),
                shipment(subtotalCents = 50_00L),
            ),
            displayCurrency = CurrencyUnit.CAD,
        )

        val convertedSubtotals = listOf(
            moneyChanger.convert(moneyOf(100_00L, currency), CurrencyUnit.CAD),
            moneyChanger.convert(moneyOf(50_00L, currency), CurrencyUnit.CAD),
        )
        assertThat(lineItems.map { it.valueMoney }).containsExactlyElementsOf(convertedSubtotals)
        assertThat(lineItems.map { it.value_ }).containsExactlyElementsOf(convertedSubtotals.map(::formatted))
    }

    private fun build(vararg shipments: BrandCartShipment): List<OrderSummaryLineItem> {
        return builder.build(
            brandToken = brandToken,
            brandShipments = shipments(*shipments),
            displayCurrency = currency,
        )
    }

    private fun shipments(vararg shipments: BrandCartShipment): BrandCartShipments {
        return BrandCartShipmentsTestFixture.create(shipments = shipments.toList())
    }

    private fun shipment(subtotalCents: Long): BrandCartShipment {
        return BrandCartShipmentsTestFixture.createShipment(
            subtotal = moneyOf(subtotalCents, currency),
            amountBelowMinimum = moneyOf(MINIMUM_CENTS - subtotalCents, currency),
        )
    }

    private fun summary(lineItem: OrderSummaryLineItem): ShipmentSubtotalSummary {
        return ShipmentSubtotalSummary(name = lineItem.name, value = lineItem.value_, valueMoney = lineItem.valueMoney)
    }

    private fun summary(name: String, amountCents: Long): ShipmentSubtotalSummary {
        val money = moneyOf(amountCents, currency)
        return ShipmentSubtotalSummary(name = name, value = formatted(money), valueMoney = money)
    }

    private fun formatted(money: FaireMoney): String = "${money.currency} ${money.amountCents}"

    private data class ShipmentSubtotalSummary(
        val name: String?,
        val value: String?,
        val valueMoney: FaireMoney?,
    )
}
