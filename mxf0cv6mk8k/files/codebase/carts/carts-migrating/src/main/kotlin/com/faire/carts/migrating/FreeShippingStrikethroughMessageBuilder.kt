package com.faire.carts.migrating

import com.faire.core.money.isNonZero
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
class FreeShippingStrikethroughMessageBuilder @Inject internal constructor(
    private val moneyFormatter: MoneyFormatter,
    private val stringTranslator: StringTranslator,
) {
    fun strikethroughShippingCostForFreeShippingMessage(
        shippingCost: FaireMoney?,
        displayCurrency: CurrencyUnit,
    ): String {
        val zeroFeeShipping = moneyFormatter.format(FaireMoney(0L, displayCurrency.code))
        val strikethroughCostForFreeShippingMessage = shippingCost?.let { cost ->
            stringTranslator.get(
                "checkout_line_items.strikethrough_estimated_shipping_cost_for_free_shipping",
                moneyFormatter.format(cost),
                zeroFeeShipping,
            ).takeIf { cost.isNonZero() }
        } ?: stringTranslator.get("checkout_line_items.strikethrough_tbd_for_free_shipping", zeroFeeShipping)

        return strikethroughCostForFreeShippingMessage
    }
}
