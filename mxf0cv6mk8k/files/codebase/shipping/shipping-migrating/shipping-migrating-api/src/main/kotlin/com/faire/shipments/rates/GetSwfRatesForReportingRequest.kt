package com.faire.shipments.rates

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.proto.shipping.Parcel
import com.faire.shipments.addresses.data.ValidatedAddresses
import org.joda.money.CurrencyUnit

data class GetSwfRatesForReportingRequest(
    val brandToken: Token<BRAND>,
    val parcels: List<Parcel>,
    val validatedAddresses: ValidatedAddresses,
    val retailerToken: Token<RETAILER>,
    val shouldFilter: Boolean,
    val brandCurrency: CurrencyUnit,
    val isInternal: Boolean,
)
