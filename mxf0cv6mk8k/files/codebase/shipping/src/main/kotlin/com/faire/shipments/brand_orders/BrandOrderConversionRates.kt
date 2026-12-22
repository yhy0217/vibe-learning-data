package com.faire.shipments.brand_orders

import com.faire.proto.data.CurrencyConversionRate

data class BrandOrderConversionRates(
    val brandToUsd: CurrencyConversionRate,
    val brandToRetailer: CurrencyConversionRate? = null,
)
