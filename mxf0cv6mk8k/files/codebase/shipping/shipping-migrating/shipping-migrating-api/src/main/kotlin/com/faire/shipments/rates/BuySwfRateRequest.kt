package com.faire.shipments.rates

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Shipment
import com.faire.shipments.brand_orders.BrandOrderConversionRates
import com.faire.shipments.shipping_rates.data.BuyShippingRateData
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

data class BuySwfRateRequest(
    val buyData: BuyShippingRateData,
    val brandToken: Token<BRAND>,
    // For logging purposes only
    val primaryBrandOrderToken: Token<BRAND_ORDER>,
    val brandCurrency: CurrencyUnit,
    val retailerCurrency: CurrencyUnit,
    val currencyConversionDateTime: DateTime?,
    val isFreeShipping: Boolean,
    val conversionRates: BrandOrderConversionRates,
    val originAddressToken: Token<ADDRESS>?,
    val destinationAddressToken: Token<ADDRESS>,
    val isPickupRequested: Boolean,
    val isSignatureRequired: Boolean,
    val isEligibleForPackagingAndHandlingCost: Boolean,
    val shippingLabelPrintingPreference: Shipment.ShippingLabelPrintingPreference?,
    val shippingCostCapRetailerCurrency: FaireMoney,
)
