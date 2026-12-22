package com.faire.shipments.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShipmentPricingPolicyType
import com.faire.shipments.purchase.OrderShippingContext
import com.faire.shipments.shipping_rates.data.ShippingRateOrder
import com.faire.shipments.shipping_rates.data.ShippingRateResultData.ShippingRateData
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

internal interface ShippingRateAdjuster {
    fun adjustRatesForOrder(
        brandToken: Token<BRAND>,
        order: ShippingRateOrder,
        currencyUnit: CurrencyUnit,
        currencyConversionDateTime: DateTime?,
        shipmentPricingPolicyType: ShipmentPricingPolicyType,
        userFundedShippingMarginBps: Double?,
    ): ShippingRateOrder

    fun adjustAndMergeRates(
        orderContext: OrderShippingContext,
        rates: List<ShippingRateData>,
        userFundedShippingMarginBps: Double?,
    ): ShippingRateData

    fun adjustLowestNegotiableRate(
        orderContext: OrderShippingContext,
        rates: List<ShippingRateData>,
        recordAdjustment: Boolean,
        shipmentPricingPolicyType: ShipmentPricingPolicyType,
    ): List<ShippingRateData>

    fun convertMoneyToCurrency(
        amount: FaireMoney,
        toCurrencyUnit: CurrencyUnit,
        currencyConversionDateTime: DateTime?,
    ): FaireMoney
}
