package com.faire.shipments.estimates

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.toToken
import com.faire.core.protos.fromProto
import com.faire.proto.data.ShippingEstimatePolicy
import com.faire.shipments.cost.BrandAndShippingWindow
import com.faire.shipments.cost.BrandOrderUnit
import com.faire.shipments.cost.BrandShippingWindow
import com.faire.shipments.cost.ShippingInferenceUnit
import com.faire.shipments.cost_prediction.BrandContactInfo
import com.faire.shipments.cost_prediction.BrandShippingInfo
import com.faire.shipments.cost_prediction.BrandShippingInfoData
import com.faire.shipments.cost_prediction.RetailerContactInfo
import com.faire.shipments.cost_prediction.ShippingCostEstimateRequest
import com.faire.shipments.cost_prediction.ShippingCostEstimateResponse
import com.faire.shipments.cost_prediction.ShippingCostEstimator
import com.faire.shipments.cost_prediction.ShippingCostEstimatorRequest
import com.faire.shipments.cost_prediction.ShippingCostEstimatorResponse
import com.faire.shipments.data.toShippingCostAddress
import com.faire.shipping.proto.GetShippingEstimatesRequest
import com.faire.shipping.proto.GetShippingEstimatesRequestResponse
import com.faire.shipping.proto.ShippingInferenceUnitItems
import com.faire.shipping.proto.ShippingInferenceUnitResult
import com.faire.shipping.proto.ShippingProductOptionInfo
import org.joda.money.CurrencyUnit
import com.faire.shipping.proto.BrandContactInfo as BrandContactInfoProto
import com.faire.shipping.proto.BrandShippingInfo as BrandShippingInfoProto
import com.faire.shipping.proto.RetailerContactInfo as RetailerContactInfoProto

fun GetShippingEstimatesRequest.toShippingCostEstimatorRequest(): ShippingCostEstimatorRequest {
    val inferenceUnitByItems: Map<ShippingInferenceUnit, List<ShippingInferenceUnitItems>> =
        inferenceUnits.groupBy { unit ->
            if (unit.brandOrderToken != null) {
                BrandOrderUnit(
                    brandOrderToken = unit.brandOrderToken!!.toToken(),
                    brandToken = unit.brandToken!!.toToken(),
                    shippingWindow = unit.shippingWindow?.fromProto(),
                )
            } else {
                BrandShippingWindow(
                    BrandAndShippingWindow(
                        brandToken = unit.brandToken!!.toToken(),
                        shippingWindow = unit.shippingWindow?.fromProto(),
                    ),
                )
            }
        }
    val productOptionsInfoByInferenceUnit = inferenceUnitByItems.mapValues { (_, units) ->
        units.flatMap { unit -> unit.items.map { it.toProductOptionShippingInfo() } }
    }
    // `isFaireSource` is per inference unit but a few historical proto requests may have multiple
    // ShippingInferenceUnitItems collapsing to the same domain inference unit; treat the union as
    // truthy (any-true wins).
    val isFaireSourceInferenceUnits = inferenceUnitByItems
        .filterValues { units -> units.any { it.isFaireSource == true } }
        .keys

    return ShippingCostEstimatorRequest(
        retailerToken = retailerToken!!.toToken(),
        retailerCurrency = CurrencyUnit.of(retailerCurrency),
        parentKey = parentKey,
        shippingAddress = shippingAddress?.toShippingCostAddress(),
        productOptionsInfoByInferenceUnit = productOptionsInfoByInferenceUnit,
        shippingEstimatePolicy = shippingEstimatePolicy ?: ShippingEstimatePolicy.ESTIMATE_ONLY,
        isUpfunnel = isUpfunnel ?: false,
        brandShippingInfoByBrandToken = brandShippingInfos.toBrandShippingInfoDataMap(),
        destinationAddress = destinationAddress,
        retailerContactInfo = retailerContactInfo?.toRetailerContactInfo(),
        isFaireSourceInferenceUnits = isFaireSourceInferenceUnits,
        useFbfStackedModel = useFbfStackedModel ?: false,
    )
}

fun ShippingCostEstimatorResponse.toGetShippingEstimatesRequestResponse(): GetShippingEstimatesRequestResponse {
    val results = inferenceUnitToCostResult.map { (unit, costResult) ->
        ShippingInferenceUnitResult(
            brandToken = unit.brandToken.id,
            shippingWindow = unit.fetchShippingWindow()?.toProto(),
            brandOrderToken = unit.fetchBrandOrderToken()?.id,
            costResult = costResult,
        )
    }
    return GetShippingEstimatesRequestResponse(
        results = results,
        shippingInferenceToken = shippingInferenceToken,
        shippingCostExplanation = shippingCostExplanation,
    )
}

fun ShippingCostEstimateRequest.toGetShippingEstimatesRequest(): GetShippingEstimatesRequest {
    val brandOrderInfo = productOptionsInfoByBrandOrder
    val inferenceUnits = if (brandOrderInfo != null) {
        brandOrderInfo.map { (key, items) ->
            ShippingInferenceUnitItems(
                brandToken = key.brandToken.id,
                shippingWindow = key.shippingWindow?.toProto(),
                brandOrderToken = key.brandOrderToken.id,
                items = items.map { it.toShippingProductOptionInfo() },
                isFaireSource = key.brandOrderToken in isFaireSourceBrandOrders,
            )
        }
    } else {
        productOptionsInfoByBrandShippingWindow.map { (key, items) ->
            ShippingInferenceUnitItems(
                brandToken = key.brandToken.id,
                shippingWindow = key.shippingWindow?.toProto(),
                items = items.map { it.toShippingProductOptionInfo() },
                isFaireSource = key in isFaireSourceBrandShippingWindows,
            )
        }
    }
    return GetShippingEstimatesRequest(
        retailerToken = retailerToken.id,
        retailerCurrency = retailerCurrency.code,
        parentKey = cartToken?.id,
        shippingAddress = shippingAddress,
        inferenceUnits = inferenceUnits,
        shippingEstimatePolicy = shippingEstimatePolicy,
        isUpfunnel = isUpfunnel,
        brandShippingInfos = brandShippingInfoByBrandToken.toBrandShippingInfoProtos(),
        destinationAddress = destinationAddress,
        retailerContactInfo = retailerContactInfo?.toProto(),
        useFbfStackedModel = useFbfStackedModel,
    )
}

fun GetShippingEstimatesRequestResponse.toShippingCostEstimateResponse(): ShippingCostEstimateResponse {
    val brandShippingWindowResults = results
        .filter { it.brandOrderToken == null }
        .associate { result ->
            BrandAndShippingWindow(
                brandToken = result.brandToken!!.toToken(),
                shippingWindow = result.shippingWindow?.fromProto(),
            ) to result.costResult!!
        }
    val brandOrderResults = results
        .filter { it.brandOrderToken != null }
        .associate { result ->
            result.brandOrderToken!!.toToken<BRAND_ORDER>() to result.costResult!!
        }
    return ShippingCostEstimateResponse(
        brandShippingWindowToCostResult = brandShippingWindowResults,
        shippingCostExplanation = shippingCostExplanation,
        shippingInferenceToken = shippingInferenceToken,
        brandOrderToCostResult = brandOrderResults.ifEmpty { null },
    )
}

private fun ShippingProductOptionInfo.toProductOptionShippingInfo(): ShippingCostEstimator.ProductOptionShippingInfo {
    return ShippingCostEstimator.ProductOptionShippingInfo(
        brandToken = brandToken!!.toToken(),
        productToken = productToken!!.toToken(),
        productOptionToken = productOptionToken!!.toToken(),
        productOptionWholesalePrice = wholesalePriceUsd!!,
        productOptionWholesalePriceRetailerCurrency = wholesalePriceRetailerCurrency!!,
        productOptionQuantity = quantity ?: 0L,
        productOptionBrandShipsFromCountry = brandShipsFromCountry?.let { Country.fromIsoCode(it) },
        taxonomyTypeToken = taxonomyTypeToken?.toToken(),
        isProductPreorderable = isPreorderable ?: false,
        shippingWindow = shippingWindow?.fromProto(),
    )
}

private fun ShippingCostEstimator.ProductOptionShippingInfo.toShippingProductOptionInfo(): ShippingProductOptionInfo {
    return ShippingProductOptionInfo(
        brandToken = brandToken.id,
        productToken = productToken.id,
        productOptionToken = productOptionToken.id,
        wholesalePriceUsd = productOptionWholesalePrice,
        wholesalePriceRetailerCurrency = productOptionWholesalePriceRetailerCurrency,
        quantity = productOptionQuantity,
        brandShipsFromCountry = productOptionBrandShipsFromCountry?.iso3166alpha3,
        taxonomyTypeToken = taxonomyTypeToken?.id,
        isPreorderable = isProductPreorderable,
        shippingWindow = shippingWindow?.toProto(),
    )
}

private fun Map<Token<BRAND>, BrandShippingInfo>.toBrandShippingInfoProtos(): List<BrandShippingInfoProto> =
    map { (brandToken, info) ->
        BrandShippingInfoProto(
            brandToken = brandToken.id,
            originAddress = info.originAddress,
            brandCurrency = info.brandCurrency.code,
            isInternal = info.isInternal,
            brandContactInfo = info.brandContactInfo?.toProto(),
        )
    }

private fun List<BrandShippingInfoProto>.toBrandShippingInfoDataMap(): Map<Token<BRAND>, BrandShippingInfoData> =
    mapNotNull { proto ->
        val brandTokenId = proto.brandToken ?: return@mapNotNull null
        brandTokenId.toToken<BRAND>() to BrandShippingInfoData(
            originAddress = proto.originAddress,
            brandCurrency = CurrencyUnit.of(
                requireNotNull(proto.brandCurrency) { "BrandShippingInfo.brandCurrency must be set" },
            ),
            isInternal = requireNotNull(proto.isInternal) { "BrandShippingInfo.isInternal must be set" },
            brandContactInfo = proto.brandContactInfo?.toBrandContactInfo(),
        )
    }.toMap()

private fun BrandContactInfo.toProto(): BrandContactInfoProto = BrandContactInfoProto(
    company = company,
    email = email,
    phoneNumber = phoneNumber,
    ownerName = ownerName,
    vat = vat,
    eori = eori,
    gst = gst,
)

private fun BrandContactInfoProto.toBrandContactInfo(): BrandContactInfo = BrandContactInfo(
    company = company,
    email = email,
    phoneNumber = phoneNumber,
    ownerName = ownerName,
    vat = vat,
    eori = eori,
    gst = gst,
)

private fun RetailerContactInfo.toProto(): RetailerContactInfoProto = RetailerContactInfoProto(
    company = company,
    email = email,
    phoneNumber = phoneNumber,
    vat = vat,
    eori = eori,
    gst = gst,
)

private fun RetailerContactInfoProto.toRetailerContactInfo(): RetailerContactInfo = RetailerContactInfo(
    company = company,
    email = email,
    phoneNumber = phoneNumber,
    vat = vat,
    eori = eori,
    gst = gst,
)
