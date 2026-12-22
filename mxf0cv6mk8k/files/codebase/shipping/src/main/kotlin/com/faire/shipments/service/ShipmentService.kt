package com.faire.shipments.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.proto.data.ShipmentPricingPolicyType
import com.faire.proto.shipping.api.GetShipWithFaireShippingRatesResponse
import com.faire.shipments.purchase.GetShippingRatesRequest
import com.faire.shipments.rates.GetSwfRatesForReportingRequest

internal interface ShipmentService {

    fun getShipWithFaireShippingRateEstimatesForCheckout(
        request: GetSwfRatesForReportingRequest,
    ): GetShipWithFaireShippingRatesResponse

    fun getShipWithFaireShippingRatesResponse(
        request: GetShippingRatesRequest,
        shouldFilter: Boolean,
    ): GetShipWithFaireShippingRatesResponse

    fun getShipmentPricingPolicyType(): ShipmentPricingPolicyType

    fun getUserFundedShippingMarginBps(
        isFreeShipping: Boolean,
        brandToken: Token<BRAND>,
    ): Double?
}
