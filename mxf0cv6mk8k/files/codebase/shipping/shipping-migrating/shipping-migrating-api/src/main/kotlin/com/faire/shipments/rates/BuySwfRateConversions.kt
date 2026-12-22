package com.faire.shipments.rates

import com.faire.api.requireRequestNotNull
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.getDateTime
import com.faire.common.getTimestamp
import com.faire.common.toFaireCurrencyUnit
import com.faire.common.toJodaCurrencyUnit
import com.faire.common.toToken
import com.faire.proto.easypost.EasyPostUserType
import com.faire.shipments.actions.definitions.client.toShipmentEvent
import com.faire.shipments.actions.definitions.client.toShipmentEventData
import com.faire.shipments.brand_orders.BrandOrderConversionRates
import com.faire.shipments.shipping_rates.data.BuyShippingRateData
import com.faire.shipping.proto.BuySwfRateBuyData
import com.faire.shipping.proto.BuySwfRateConversionRates
import com.faire.shipping.proto.BuySwfRateRpcRequest
import com.faire.shipping.proto.BuySwfRateRpcResponse
import com.google.gson.Gson

fun BuySwfRateRequest.toRpcRequest(): BuySwfRateRpcRequest {
    return BuySwfRateRpcRequest(
        buyData = buyData.toBuySwfRateBuyData(),
        brandToken = brandToken.id,
        primaryBrandOrderToken = primaryBrandOrderToken.id,
        brandCurrency = brandCurrency.toFaireCurrencyUnit(),
        retailerCurrency = retailerCurrency.toFaireCurrencyUnit(),
        currencyConversionDateTime = currencyConversionDateTime?.getTimestamp(),
        isFreeShipping = isFreeShipping,
        conversionRates = conversionRates.toBuySwfRateConversionRates(),
        originAddressToken = originAddressToken?.id,
        destinationAddressToken = destinationAddressToken.id,
        isPickupRequested = isPickupRequested,
        isSignatureRequired = isSignatureRequired,
        isEligibleForPackagingAndHandlingCost = isEligibleForPackagingAndHandlingCost,
        shippingLabelPrintingPreference = shippingLabelPrintingPreference,
        shippingCostCapRetailerCurrency = shippingCostCapRetailerCurrency,
    )
}

fun BuySwfRateRpcRequest.toBuySwfRateRequest(): BuySwfRateRequest {
    return BuySwfRateRequest(
        buyData = requireRequestNotNull(buyData) { "buyData is required" }.toBuyShippingRateData(),
        brandToken = requireRequestNotNull(brandToken) { "brandToken is required" }.toToken(),
        primaryBrandOrderToken = requireRequestNotNull(primaryBrandOrderToken) {
            "primaryBrandOrderToken is required"
        }.toToken<BRAND_ORDER>(),
        brandCurrency = requireRequestNotNull(brandCurrency) { "brandCurrency is required" }.toJodaCurrencyUnit(),
        retailerCurrency = requireRequestNotNull(retailerCurrency) { "retailerCurrency is required" }.toJodaCurrencyUnit(),
        currencyConversionDateTime = currencyConversionDateTime?.getDateTime(),
        isFreeShipping = isFreeShipping ?: false,
        conversionRates = requireRequestNotNull(conversionRates) { "conversionRates is required" }.toBrandOrderConversionRates(),
        originAddressToken = originAddressToken?.toToken<ADDRESS>(),
        destinationAddressToken = requireRequestNotNull(destinationAddressToken) { "destinationAddressToken is required" }.toToken(),
        isPickupRequested = isPickupRequested ?: false,
        isSignatureRequired = isSignatureRequired ?: false,
        isEligibleForPackagingAndHandlingCost = isEligibleForPackagingAndHandlingCost ?: false,
        shippingLabelPrintingPreference = shippingLabelPrintingPreference,
        shippingCostCapRetailerCurrency = requireRequestNotNull(shippingCostCapRetailerCurrency) {
            "shippingCostCapRetailerCurrency is required"
        },
    )
}

fun BuySwfRateResult.toRpcResponse(gson: Gson): BuySwfRateRpcResponse {
    return BuySwfRateRpcResponse(
        shipmentEvents = shipmentEvents.map { it.toShipmentEventData(gson) },
        carrier = carrier,
        service = service,
        shippingLabelCost = shippingLabelCost,
        uncappedRetailerCostInRetailerCurrency = uncappedRetailerCostInRetailerCurrency,
        purchasedParcels = purchasedParcels,
    )
}

fun BuySwfRateRpcResponse.toBuySwfRateResult(): BuySwfRateResult {
    return BuySwfRateResult(
        shipmentEvents = shipmentEvents.map { it.toShipmentEvent() },
        carrier = carrier ?: "",
        service = service ?: "",
        shippingLabelCost = shippingLabelCost,
        uncappedRetailerCostInRetailerCurrency = uncappedRetailerCostInRetailerCurrency,
        purchasedParcels = purchasedParcels,
    )
}

private fun BuyShippingRateData.toBuySwfRateBuyData(): BuySwfRateBuyData {
    return BuySwfRateBuyData(
        apiVendor = apiVendor,
        apiVendorOrderId = apiVendorOrderId,
        apiVendorParcelId = apiVendorParcelId,
        apiVendorRateId = apiVendorRateId,
        serviceName = serviceName,
        carrierName = carrierName,
        shippingAndHandlingCost = shippingAndHandlingCost,
        userType = userType,
    )
}

private fun BuySwfRateBuyData.toBuyShippingRateData(): BuyShippingRateData {
    return BuyShippingRateData(
        apiVendor = requireRequestNotNull(apiVendor) { "apiVendor is required" },
        apiVendorOrderId = apiVendorOrderId,
        apiVendorParcelId = apiVendorParcelId,
        apiVendorRateId = apiVendorRateId,
        serviceName = serviceName ?: "",
        carrierName = carrierName ?: "",
        shippingAndHandlingCost = shippingAndHandlingCost,
        userType = userType ?: EasyPostUserType.EASY_POST_USER_TYPE_UNKNOWN,
    )
}

private fun BrandOrderConversionRates.toBuySwfRateConversionRates(): BuySwfRateConversionRates {
    return BuySwfRateConversionRates(
        brandToUsd = brandToUsd,
        brandToRetailer = brandToRetailer,
    )
}

private fun BuySwfRateConversionRates.toBrandOrderConversionRates(): BrandOrderConversionRates {
    return BrandOrderConversionRates(
        brandToUsd = requireRequestNotNull(brandToUsd) { "brandToUsd is required" },
        brandToRetailer = brandToRetailer,
    )
}
