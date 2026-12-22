package com.faire.shipments

import com.faire.address.AddressFixtures.USA_ADDRESS_BOSTON
import com.faire.address.AddressFixtures.USA_ADDRESS_NEW_YORK
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.core.money.moneyOf
import com.faire.proto.data.Address
import com.faire.proto.data.CurrencyConversionRate
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Shipment
import com.faire.proto.data.ShippingRate
import com.faire.proto.easypost.EasyPostUserType
import com.faire.proto.easypost.EasyPostUserType.EASY_POST_USER_TYPE_UNKNOWN
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.shipping.Parcel
import com.faire.proto.shipping.api.GetShipWithFaireShippingRatesResponse
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.addresses.data.ValidatedAddresses
import com.faire.shipments.brand_orders.BrandOrderConversionRates
import com.faire.shipments.purchase.DutiesBillTo
import com.faire.shipments.purchase.GetShippingRatesRequest
import com.faire.shipments.purchase.OrderShippingContext
import com.faire.shipments.purchase.ShipmentContentInfo
import com.faire.shipments.purchase.ShipmentPricingConfig
import com.faire.shipments.purchase.ShipmentPurchaserInformation
import com.faire.shipments.purchase.ShipmentReceiverInformation
import com.faire.shipments.purchase.ShippingPreferences
import com.faire.shipments.rates.BuySwfRateRequest
import com.faire.shipments.rates.BuySwfRateResult
import com.faire.shipments.service.ShipWithFaireRateBuyer
import com.faire.shipments.service.ShipmentService
import com.faire.shipments.shipping_rates.data.BuyShippingRateData
import com.faire.shipments.shipping_rates.data.CustomsItemData
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime

@Singleton
class ShipWithFaireTestHelper @Inject internal constructor(
    private val shipmentService: ShipmentService,
    private val shipWithFaireRateBuyer: ShipWithFaireRateBuyer,
) {
    fun getShipWithFaireShippingRates(
        brandToken: Token<BRAND>,
        parcels: List<Parcel> = listOf(DEFAULT_PARCEL),
        fromAddress: ExpandedAddress = DEFAULT_FROM_ADDRESS,
        toAddress: ExpandedAddress = DEFAULT_TO_ADDRESS,
        shouldFilter: Boolean = false,
        externalReference: String = DEFAULT_EXTERNAL_REFERENCE,
        currency: CurrencyUnit = USD,
        isFreeShipping: Boolean = false,
        contactEmail: String? = null,
        contactName: String? = null,
        receiverUserIdentifier: String = DEFAULT_RECEIVER_USER_IDENTIFIER,
        customsItems: List<CustomsItemData> = listOf(),
        containsAlcohol: Boolean = false,
        containsFoodAndBeverageProducts: Boolean = false,
        isInternalShipment: Boolean = false,
        dutiesTaxesAndFeesBilledTo: DutiesBillTo = DutiesBillTo.RETAILER,
        shippingPreferences: ShippingPreferences = ShippingPreferences(),
    ): GetShipWithFaireShippingRatesResponse {
        return shipmentService.getShipWithFaireShippingRatesResponse(
            request = buildGetShippingRatesRequest(
                brandToken = brandToken,
                parcels = parcels,
                fromAddress = fromAddress,
                toAddress = toAddress,
                externalReference = externalReference,
                currency = currency,
                isFreeShipping = isFreeShipping,
                contactEmail = contactEmail,
                contactName = contactName,
                receiverUserIdentifier = receiverUserIdentifier,
                customsItems = customsItems,
                containsAlcohol = containsAlcohol,
                containsFoodAndBeverageProducts = containsFoodAndBeverageProducts,
                isInternalShipment = isInternalShipment,
                dutiesTaxesAndFeesBilledTo = dutiesTaxesAndFeesBilledTo,
                shippingPreferences = shippingPreferences,
            ),
            shouldFilter = shouldFilter,
        )
    }

    fun getShipWithFaireShippingRates(
        brandToken: Token<BRAND>,
        parcels: List<Parcel>,
        senderAddress: Address,
        recipientAddress: Address,
        shouldFilter: Boolean = false,
        externalReference: String = DEFAULT_EXTERNAL_REFERENCE,
        currency: CurrencyUnit = USD,
        isFreeShipping: Boolean = false,
        contactEmail: String? = null,
        contactName: String? = null,
        senderCompany: String = DEFAULT_COMPANY,
        recipientCompany: String = DEFAULT_COMPANY,
        senderPhoneNumber: String = DEFAULT_PHONE_NUMBER,
        recipientPhoneNumber: String = DEFAULT_PHONE_NUMBER,
    ): GetShipWithFaireShippingRatesResponse {
        return getShipWithFaireShippingRates(
            brandToken = brandToken,
            parcels = parcels,
            fromAddress = expandedTestAddress(
                address = senderAddress,
                company = senderCompany,
                email = contactEmail,
                phoneNumber = senderPhoneNumber,
            ),
            toAddress = expandedTestAddress(
                address = recipientAddress,
                company = recipientCompany,
                email = null,
                phoneNumber = recipientPhoneNumber,
            ),
            shouldFilter = shouldFilter,
            externalReference = externalReference,
            currency = currency,
            isFreeShipping = isFreeShipping,
            contactEmail = contactEmail,
            contactName = contactName,
        )
    }

    fun buyShipWithFaireShippingRate(
        brandToken: Token<BRAND>,
        rate: ShippingRate,
        originAddressToken: Token<ADDRESS>,
        destinationAddressToken: Token<ADDRESS>,
        primaryBrandOrderToken: Token<BRAND_ORDER> = Token.generate(),
        brandCurrency: CurrencyUnit = USD,
        retailerCurrency: CurrencyUnit = USD,
        isFreeShipping: Boolean = false,
        conversionRates: BrandOrderConversionRates = identityConversionRates(brandCurrency),
        shippingAndHandlingCost: FaireMoney? = null,
        isPickupRequested: Boolean = false,
        isSignatureRequired: Boolean = false,
        isEligibleForPackagingAndHandlingCost: Boolean = false,
        shippingLabelPrintingPreference: Shipment.ShippingLabelPrintingPreference? = null,
        shippingCostCapRetailerCurrency: FaireMoney = moneyOf(DEFAULT_SHIPPING_COST_CAP_CENTS, retailerCurrency),
        userType: EasyPostUserType = EASY_POST_USER_TYPE_UNKNOWN,
        currencyConversionDateTime: DateTime? = null,
    ): BuySwfRateResult {
        return shipWithFaireRateBuyer.buyShipWithFaireRateAndAdjust(
            BuySwfRateRequest(
                buyData = BuyShippingRateData(
                    apiVendor = rate.apiVendor!!,
                    apiVendorOrderId = rate.apiVendorOrderId!!,
                    serviceName = rate.serviceName!!,
                    carrierName = rate.carrierName!!,
                    apiVendorParcelId = null,
                    apiVendorRateId = null,
                    shippingAndHandlingCost = shippingAndHandlingCost,
                    userType = userType,
                ),
                brandToken = brandToken,
                primaryBrandOrderToken = primaryBrandOrderToken,
                brandCurrency = brandCurrency,
                retailerCurrency = retailerCurrency,
                currencyConversionDateTime = currencyConversionDateTime,
                isFreeShipping = isFreeShipping,
                conversionRates = conversionRates,
                originAddressToken = originAddressToken,
                destinationAddressToken = destinationAddressToken,
                isPickupRequested = isPickupRequested,
                isSignatureRequired = isSignatureRequired,
                isEligibleForPackagingAndHandlingCost = isEligibleForPackagingAndHandlingCost,
                shippingLabelPrintingPreference = shippingLabelPrintingPreference,
                shippingCostCapRetailerCurrency = shippingCostCapRetailerCurrency,
            ),
        )
    }

    private fun buildGetShippingRatesRequest(
        brandToken: Token<BRAND>,
        parcels: List<Parcel> = listOf(DEFAULT_PARCEL),
        fromAddress: ExpandedAddress = DEFAULT_FROM_ADDRESS,
        toAddress: ExpandedAddress = DEFAULT_TO_ADDRESS,
        externalReference: String = DEFAULT_EXTERNAL_REFERENCE,
        currency: CurrencyUnit = USD,
        isFreeShipping: Boolean = false,
        contactEmail: String? = null,
        contactName: String? = null,
        receiverUserIdentifier: String = DEFAULT_RECEIVER_USER_IDENTIFIER,
        customsItems: List<CustomsItemData> = listOf(),
        containsAlcohol: Boolean = false,
        containsFoodAndBeverageProducts: Boolean = false,
        isInternalShipment: Boolean = false,
        dutiesTaxesAndFeesBilledTo: DutiesBillTo = DutiesBillTo.RETAILER,
        shippingPreferences: ShippingPreferences = ShippingPreferences(),
    ): GetShippingRatesRequest {
        return GetShippingRatesRequest(
            validatedAddresses = ValidatedAddresses(fromAddress = fromAddress, toAddress = toAddress),
            parcels = parcels,
            customsItems = customsItems,
            contentInfo = ShipmentContentInfo(
                containsAlcohol = containsAlcohol,
                containsFoodAndBeverageProducts = containsFoodAndBeverageProducts,
            ),
            orderContext = OrderShippingContext(
                externalReference = externalReference,
                currency = currency,
                shipperInformation = ShipmentPurchaserInformation(
                    userIdentifier = brandToken.id,
                    contactEmail = contactEmail,
                    contactName = contactName,
                ),
                receiverInformation = ShipmentReceiverInformation(
                    userIdentifier = receiverUserIdentifier,
                    emailAddress = null,
                ),
                isFreeShipping = isFreeShipping,
            ),
            isInternalShipment = isInternalShipment,
            pricingConfig = ShipmentPricingConfig(dutiesTaxesAndFeesBilledTo = dutiesTaxesAndFeesBilledTo),
            shippingPreferences = shippingPreferences,
        )
    }

    companion object {
        const val DEFAULT_EXTERNAL_REFERENCE = "test-ref"
        const val DEFAULT_RECEIVER_USER_IDENTIFIER = "test-receiver"
        const val DEFAULT_COMPANY = "Test"
        const val DEFAULT_PHONE_NUMBER = "5555555555"
        const val DEFAULT_SHIPPING_COST_CAP_CENTS = 100_00L

        val DEFAULT_PARCEL = Parcel(
            dimension = Dimension(length = 12.0, width = 12.0, height = 12.0, unit = DistanceUnit.INCHES),
            weight = Weight(weightValue = 10.0, weightUnit = MassUnit.POUNDS),
        )

        val DEFAULT_FROM_ADDRESS = expandedTestAddress(USA_ADDRESS_NEW_YORK)
        val DEFAULT_TO_ADDRESS = expandedTestAddress(USA_ADDRESS_BOSTON)

        private fun expandedTestAddress(
            address: Address,
            company: String = DEFAULT_COMPANY,
            email: String? = null,
            phoneNumber: String = DEFAULT_PHONE_NUMBER,
        ): ExpandedAddress {
            return ExpandedAddress(
                address = address,
                company = company,
                email = email,
                phoneNumber = phoneNumber,
            )
        }

        fun identityConversionRates(currencyUnit: CurrencyUnit = USD): BrandOrderConversionRates {
            val identityRate = CurrencyConversionRate(
                fromCurrency = currencyUnit.code,
                toCurrency = currencyUnit.code,
                rate = 1.0,
            )
            return BrandOrderConversionRates(
                brandToUsd = identityRate,
                brandToRetailer = identityRate,
            )
        }
    }
}
