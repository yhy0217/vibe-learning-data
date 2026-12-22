package com.faire.shipments.rates

import com.faire.address.Country
import com.faire.api.requireRequestNotNull
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.getDateTime
import com.faire.common.getTimestamp
import com.faire.common.toToken
import com.faire.core.email.EmailAddress
import com.faire.core.protos.toUnit
import com.faire.proto.data.Address
import com.faire.proto.data.FaireMoney
import com.faire.proto.easypost.EasyPostAddress
import com.faire.proto.easypost.EasyPostCustomsItem
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.shipping.Parcel
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.addresses.data.ValidatedAddresses
import com.faire.shipments.purchase.DutiesBillTo
import com.faire.shipments.purchase.GetShippingRatesRequest
import com.faire.shipments.purchase.Incoterms
import com.faire.shipments.purchase.OrderShippingContext
import com.faire.shipments.purchase.ShipmentContentInfo
import com.faire.shipments.purchase.ShipmentPricingConfig
import com.faire.shipments.purchase.ShipmentPurchaserInformation
import com.faire.shipments.purchase.ShipmentReceiverInformation
import com.faire.shipments.purchase.ShippingPreferences
import com.faire.shipments.shipping_rates.data.CustomsItemData
import com.faire.shipping.proto.GetSwfRatesContentInfo
import com.faire.shipping.proto.GetSwfRatesCustomsItem
import com.faire.shipping.proto.GetSwfRatesExpandedAddress
import com.faire.shipping.proto.GetSwfRatesForReportingRpcRequest
import com.faire.shipping.proto.GetSwfRatesOrderShippingContext
import com.faire.shipping.proto.GetSwfRatesPricingConfig
import com.faire.shipping.proto.GetSwfRatesPurchaserInfo
import com.faire.shipping.proto.GetSwfRatesReceiverInfo
import com.faire.shipping.proto.GetSwfRatesRpcRequest
import com.faire.shipping.proto.GetSwfRatesShippingPreferences
import com.faire.shipping.proto.GetSwfRatesValidatedAddresses
import org.joda.money.CurrencyUnit

fun GetShippingRatesRequest.toGetSwfRatesRpcRequest(): GetSwfRatesRpcRequest {
    return GetSwfRatesRpcRequest(
        validatedAddresses = validatedAddresses.toGetSwfRatesValidatedAddresses(),
        parcels = parcels,
        customsItems = customsItems.map { it.toGetSwfRatesCustomsItem() },
        contentInfo = contentInfo.toGetSwfRatesContentInfo(),
        orderContext = orderContext.toGetSwfRatesOrderShippingContext(),
        isInternalShipment = isInternalShipment,
        pricingConfig = pricingConfig.toGetSwfRatesPricingConfig(),
        shippingPreferences = shippingPreferences.toGetSwfRatesShippingPreferences(),
    )
}

fun GetSwfRatesRpcRequest.toGetShippingRatesRequest(): GetShippingRatesRequest {
    return GetShippingRatesRequest(
        validatedAddresses = validatedAddresses!!.toValidatedAddresses(),
        parcels = parcels,
        customsItems = customsItems.map { it.toCustomsItemData() },
        contentInfo = contentInfo!!.toShipmentContentInfo(),
        orderContext = orderContext!!.toOrderShippingContext(),
        isInternalShipment = isInternalShipment ?: false,
        pricingConfig = pricingConfig!!.toShipmentPricingConfig(),
        shippingPreferences = shippingPreferences?.toShippingPreferences() ?: ShippingPreferences(),
    )
}

/**
 * Wraps an [EasyPostAddress] into a vendor-neutral [GetSwfRatesExpandedAddress] for the RPC
 * boundary.
 */
fun EasyPostAddress.toGetSwfRatesExpandedAddress(): GetSwfRatesExpandedAddress {
    val resolvedCountry = country?.let { Country.fromIsoCode(it) }
    return GetSwfRatesExpandedAddress(
        address = Address(
            name = name,
            address1 = street1,
            address2 = street2,
            city = city,
            state = state,
            postalCode = zip,
            country = resolvedCountry?.iso3166alpha2?.name ?: country,
            iso3CountryCode = resolvedCountry?.iso3166alpha3,
            phoneNumber = phone,
        ),
        company = company,
        email = email,
        phoneNumber = phone,
    )
}

/**
 * Unwraps a [GetSwfRatesExpandedAddress] into an [EasyPostAddress]. Mirrors only the fields
 * populated by the monolith's return-shipment buy path
 */
fun GetSwfRatesExpandedAddress.toEasyPostAddress(): EasyPostAddress {
    val address = checkNotNull(address) { "address is required on senderAddress / recipientAddress" }
    return EasyPostAddress(
        name = address.name,
        company = company,
        street1 = address.address1,
        street2 = address.address2,
        city = address.city,
        state = address.state,
        zip = address.postalCode,
        country = Country.fromIsoCode(address.country)?.iso3166alpha2?.name ?: address.country,
        phone = phoneNumber ?: address.phoneNumber,
        email = email,
    )
}

fun EasyPostCustomsItem.toGetSwfRatesCustomsItem(): GetSwfRatesCustomsItem {
    val faireMoney = value_?.let { dollars ->
        FaireMoney(amountCents = (dollars * 100f).toLong(), currency = currency ?: "USD")
    }
    return GetSwfRatesCustomsItem(
        description = description,
        quantity = quantity?.toLong(),
        // EasyPost passes the customs value in dollars (not cents); rebuild as FaireMoney.
        value_ = faireMoney,
        weight = weight?.let { Weight(weightValue = it.toDouble(), weightUnit = MassUnit.OUNCES) },
        hsTariffNumber = hs_tariff_number,
        itemIdentifier = code,
        originCountry = origin_country?.let { Country.fromIsoCode(it)?.iso3166alpha3 },
    )
}

fun GetSwfRatesCustomsItem.toEasyPostCustomsItem(): EasyPostCustomsItem {
    val value = checkNotNull(value_) { "customsItem.value is required" }
    return EasyPostCustomsItem(
        code = itemIdentifier,
        description = description,
        origin_country = originCountry?.let { Country.fromIsoCode(it)?.iso3166alpha2?.name },
        weight = weight?.toUnit(MassUnit.OUNCES)?.weightValue?.toFloat(),
        quantity = quantity?.toFloat(),
        hs_tariff_number = hsTariffNumber,
        // EasyPost requires the value in dollars (not cents).
        value_ = value.amountCents?.let { it / 100f },
        currency = value.currency,
    )
}

private fun ValidatedAddresses.toGetSwfRatesValidatedAddresses(): GetSwfRatesValidatedAddresses {
    return GetSwfRatesValidatedAddresses(
        fromAddress = fromAddress.toGetSwfRatesExpandedAddress(),
        toAddress = toAddress.toGetSwfRatesExpandedAddress(),
    )
}

private fun GetSwfRatesValidatedAddresses.toValidatedAddresses(): ValidatedAddresses {
    return ValidatedAddresses(
        fromAddress = fromAddress!!.toExpandedAddress(),
        toAddress = toAddress!!.toExpandedAddress(),
    )
}

private fun ExpandedAddress.toGetSwfRatesExpandedAddress(): GetSwfRatesExpandedAddress {
    return GetSwfRatesExpandedAddress(
        address = address,
        company = company,
        email = email,
        phoneNumber = phoneNumber,
        ownerName = ownerName,
        vat = vat,
        eori = eori,
        gst = gst,
    )
}

private fun GetSwfRatesExpandedAddress.toExpandedAddress(): ExpandedAddress {
    return ExpandedAddress(
        address = address ?: Address(country = ISO3166Alpha3.USA.name),
        company = company ?: "",
        email = email,
        phoneNumber = phoneNumber,
        ownerName = ownerName,
        vat = vat,
        eori = eori,
        gst = gst,
    )
}

private fun CustomsItemData.toGetSwfRatesCustomsItem(): GetSwfRatesCustomsItem {
    return GetSwfRatesCustomsItem(
        description = description,
        quantity = quantity,
        value_ = value,
        weight = weight,
        hsTariffNumber = hsTariffNumber,
        itemIdentifier = itemIdentifier,
        originCountry = originCountry,
    )
}

private fun GetSwfRatesCustomsItem.toCustomsItemData(): CustomsItemData {
    return CustomsItemData(
        description = description ?: "",
        quantity = quantity ?: 0L,
        value = value_!!,
        weight = weight!!,
        hsTariffNumber = hsTariffNumber,
        itemIdentifier = itemIdentifier ?: "",
        originCountry = originCountry ?: ISO3166Alpha3.USA,
    )
}

private fun ShipmentContentInfo.toGetSwfRatesContentInfo(): GetSwfRatesContentInfo {
    return GetSwfRatesContentInfo(
        containsAlcohol = containsAlcohol,
        containsFoodAndBeverageProducts = containsFoodAndBeverageProducts,
    )
}

private fun GetSwfRatesContentInfo.toShipmentContentInfo(): ShipmentContentInfo {
    return ShipmentContentInfo(
        containsAlcohol = containsAlcohol ?: false,
        containsFoodAndBeverageProducts = containsFoodAndBeverageProducts ?: false,
    )
}

private fun OrderShippingContext.toGetSwfRatesOrderShippingContext(): GetSwfRatesOrderShippingContext {
    return GetSwfRatesOrderShippingContext(
        externalReference = externalReference,
        currency = currency.code,
        shipperInformation = shipperInformation.toGetSwfRatesPurchaserInfo(),
        receiverInformation = receiverInformation.toGetSwfRatesReceiverInfo(),
        currencyConversionDateTime = currencyConversionDateTime?.getTimestamp(),
        invoiceNumber = invoiceNumber,
        contentDescription = contentDescription,
        isFreeShipping = isFreeShipping,
    )
}

private fun GetSwfRatesOrderShippingContext.toOrderShippingContext(): OrderShippingContext {
    return OrderShippingContext(
        externalReference = externalReference ?: "",
        currency = CurrencyUnit.of(currency ?: "USD"),
        shipperInformation = shipperInformation!!.toShipmentPurchaserInformation(),
        receiverInformation = receiverInformation!!.toShipmentReceiverInformation(),
        currencyConversionDateTime = currencyConversionDateTime?.getDateTime(),
        invoiceNumber = invoiceNumber,
        contentDescription = contentDescription,
        isFreeShipping = isFreeShipping ?: false,
    )
}

private fun ShipmentPurchaserInformation.toGetSwfRatesPurchaserInfo(): GetSwfRatesPurchaserInfo {
    return GetSwfRatesPurchaserInfo(
        userIdentifier = userIdentifier,
        contactEmail = contactEmail,
        contactName = contactName,
    )
}

private fun GetSwfRatesPurchaserInfo.toShipmentPurchaserInformation(): ShipmentPurchaserInformation {
    return ShipmentPurchaserInformation(
        userIdentifier = userIdentifier ?: "",
        contactEmail = contactEmail,
        contactName = contactName,
    )
}

private fun ShipmentReceiverInformation.toGetSwfRatesReceiverInfo(): GetSwfRatesReceiverInfo {
    return GetSwfRatesReceiverInfo(
        userIdentifier = userIdentifier,
        emailAddress = emailAddress?.emailAddress,
    )
}

private fun GetSwfRatesReceiverInfo.toShipmentReceiverInformation(): ShipmentReceiverInformation {
    return ShipmentReceiverInformation(
        userIdentifier = userIdentifier ?: "",
        emailAddress = emailAddress?.let { EmailAddress(it) },
    )
}

private fun ShipmentPricingConfig.toGetSwfRatesPricingConfig(): GetSwfRatesPricingConfig {
    return GetSwfRatesPricingConfig(
        dutiesTaxesAndFeesBilledTo = dutiesTaxesAndFeesBilledTo.name,
    )
}

private fun GetSwfRatesPricingConfig.toShipmentPricingConfig(): ShipmentPricingConfig {
    return ShipmentPricingConfig(
        dutiesTaxesAndFeesBilledTo = dutiesTaxesAndFeesBilledTo
            ?.let { DutiesBillTo.valueOf(it) }
            ?: DutiesBillTo.RETAILER,
    )
}

private fun ShippingPreferences.toGetSwfRatesShippingPreferences(): GetSwfRatesShippingPreferences {
    return GetSwfRatesShippingPreferences(
        signatureRequired = signatureRequired,
        incoterms = incoterms?.name,
        labelFormat = labelFormat,
        labelSize = labelSize,
    )
}

private fun GetSwfRatesShippingPreferences.toShippingPreferences(): ShippingPreferences {
    return ShippingPreferences(
        signatureRequired = signatureRequired ?: false,
        incoterms = incoterms?.let { Incoterms.valueOf(it) },
        labelFormat = labelFormat,
        labelSize = labelSize,
    )
}

fun toGetSwfRatesForReportingRpcRequest(
    brandToken: Token<BRAND>,
    parcels: List<Parcel>,
    validatedAddresses: ValidatedAddresses,
    retailerToken: Token<RETAILER>,
    shouldFilter: Boolean,
    brandCurrency: CurrencyUnit,
    isInternal: Boolean,
): GetSwfRatesForReportingRpcRequest {
    return GetSwfRatesForReportingRpcRequest(
        brandToken = brandToken.id,
        parcels = parcels,
        validatedAddresses = validatedAddresses.toGetSwfRatesValidatedAddresses(),
        retailerToken = retailerToken.id,
        shouldFilter = shouldFilter,
        brandCurrency = brandCurrency.code,
        isInternal = isInternal,
    )
}

fun GetSwfRatesForReportingRpcRequest.toGetSwfRatesForReportingRequest(): GetSwfRatesForReportingRequest {
    return GetSwfRatesForReportingRequest(
        brandToken = requireRequestNotNull(brandToken) { "brandToken is required" }.toToken(),
        parcels = parcels,
        validatedAddresses = requireRequestNotNull(validatedAddresses) {
            "validatedAddresses is required"
        }.toValidatedAddresses(),
        retailerToken = requireRequestNotNull(retailerToken) { "retailerToken is required" }.toToken(),
        shouldFilter = shouldFilter ?: true,
        brandCurrency = CurrencyUnit.of(brandCurrency ?: "USD"),
        isInternal = isInternal ?: false,
    )
}
