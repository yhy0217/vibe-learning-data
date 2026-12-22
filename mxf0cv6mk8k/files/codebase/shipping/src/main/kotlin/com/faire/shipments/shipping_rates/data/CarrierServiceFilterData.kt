package com.faire.shipments.shipping_rates.data

import com.faire.address.Country

internal data class CarrierServiceFilterData(
    val shipsFromCountry: Country,
    val shipsToCountry: Country,
    val productOriginCountries: Set<Country>,
    val brandOrderContainsFoodAndBeverageProducts: Boolean = false,
)
