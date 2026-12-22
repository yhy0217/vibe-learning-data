package com.faire.carts.v2

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.money.MoneyChanger
import com.faire.proto.data.LineItemStyle
import com.faire.proto.data.OrderSummaryLineItem
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
internal class ShipmentSubtotalLineItemsBuilder @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val moneyChanger: MoneyChanger,
    private val moneyFormatter: MoneyFormatter,
) {
    fun build(
        brandToken: Token<BRAND>,
        brandShipments: BrandCartShipments?,
        displayCurrency: CurrencyUnit,
    ): List<OrderSummaryLineItem> {
        val shipments = brandShipments?.shipments ?: return listOf()
        if (shipments.size <= 1) {
            return listOf()
        }

        val anyAboveMinimum = shipments.any { it.isAboveMinimum }
        return shipments.mapIndexedNotNull { index, shipment ->
            if (anyAboveMinimum && !shipment.isAboveMinimum) {
                return@mapIndexedNotNull null
            }

            val subtotal = moneyChanger.convert(shipment.subtotal, displayCurrency)
            OrderSummaryLineItem(
                name = stringTranslator.get(
                    "checkout_line_items.shipment_subtotal",
                    mapOf("position" to index + 1),
                ),
                brandToken = brandToken.id,
                value_ = moneyFormatter.format(subtotal),
                valueMoney = subtotal,
                style = LineItemStyle.SHIPMENT_SUBTOTAL,
            )
        }
    }
}
