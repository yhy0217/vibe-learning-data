package com.faire.shipments.shipping_rates.data

import com.faire.proto.data.FaireMoney
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.measurements.Weight

data class CustomsItemData(
    val description: String,
    val quantity: Long,
    val value: FaireMoney,
    val weight: Weight,
    val hsTariffNumber: String?,
    val itemIdentifier: String,
    val originCountry: ISO3166Alpha3,
)
