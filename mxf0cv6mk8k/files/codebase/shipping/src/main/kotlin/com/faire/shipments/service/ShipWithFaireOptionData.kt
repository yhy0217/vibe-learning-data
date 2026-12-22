package com.faire.shipments.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.proto.data.Address
import com.faire.proto.iso3166.ISO3166Alpha3

data class ShipWithFaireOptionData(
    val brandToken: Token<BRAND>,
    val shipFromAddress: Address?,
    val shipFromCountry: ISO3166Alpha3,
    val shipToAddress: Address?,
    val shipToCountry: ISO3166Alpha3?,
    val isBrandInternal: Boolean,
)
