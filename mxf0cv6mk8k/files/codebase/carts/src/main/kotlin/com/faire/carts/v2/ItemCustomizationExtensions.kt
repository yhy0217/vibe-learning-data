package com.faire.carts.v2

import com.faire.money.MoneyChanger
import com.faire.proto.data.ItemCustomization
import org.joda.money.CurrencyUnit

internal fun ItemCustomization.convertAdditionalCharge(
    moneyChanger: MoneyChanger,
    targetCurrency: CurrencyUnit,
): ItemCustomization {
    val convertedCharge = additionalCharge?.let { moneyChanger.convert(it, targetCurrency) }
    return this.copy(
        additionalCharge = convertedCharge,
        additionalChargeCents = convertedCharge?.amountCents,
    )
}
