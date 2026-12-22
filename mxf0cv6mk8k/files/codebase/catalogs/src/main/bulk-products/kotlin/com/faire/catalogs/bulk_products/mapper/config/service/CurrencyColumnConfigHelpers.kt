package com.faire.catalogs.bulk_products.mapper.config.service

import org.joda.money.CurrencyUnit

internal fun keepPriceIfSameCurrency(
    currency: CurrencyUnit,
    targetCurrency: CurrencyUnit,
    originalPrice: String,
): String {
    return if (currency == targetCurrency) {
        originalPrice
    } else {
        ""
    }
}
