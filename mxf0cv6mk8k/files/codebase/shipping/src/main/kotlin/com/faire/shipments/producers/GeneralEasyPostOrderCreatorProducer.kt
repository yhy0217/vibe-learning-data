package com.faire.shipments.producers

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.ADDRESS
import com.faire.common.toToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.easypost.EasyPostUserType
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.iso3166.ISO3166Alpha3.USA
import com.faire.proto.shipping.ShipWithFaireCarrierAccount
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting.ENABLE_UPS_DAP_USA_TO_INTERNATIONAL_260609
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentCarrier.UPS
import com.faire.shipments.ShipmentCarrier.UPS_SUREPOST
import com.faire.shipments.service.ShippingRateService
import com.faire.shipments.ship_with_faire.ShipWithFaireService
import com.faire.shipments.shipping_rates.data.ShippingRateResultData
import com.faire.shipments.ups_dap.CoreShipmentSetting.ENABLE_UPS_FALLBACK_FROM_UPS_DAP_FOR_BLACKLISTED_ADDRESSES_260512
import com.faire.shipments.ups_dap.UpsDapCorridorEligibility
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * This producer is responsible for creating shipping rates using EasyPost for general use cases.
 * It filters out regular UPS accounts for UPS DAP-eligible shipments unless delayed output filtering is enabled.
 */
@Singleton
internal class GeneralEasyPostOrderCreatorProducer @Inject constructor(
    private val shippingRateService: ShippingRateService,
    private val shipWithFaireService: ShipWithFaireService,
    private val settings: Settings,
) : Producer {

    @Produces
    fun produces(input: CarrierRatesGraph.Input): ShippingRateResultData {
        if (!input.enableUpsDap || input.dutiesTaxesAndFeesBilledToFaire) return ShippingRateResultData(listOf(), listOf())

        val fromAddressToken = input.validatedAddresses.fromAddress.address.token?.toToken<TokenType.ADDRESS>()
        val fromCountry = input.validatedAddresses.fromAddress.countryCode
        val toCountry = input.validatedAddresses.toAddress.countryCode

        val shouldFilterRegularUpsAfterUpsDapRates = settings.get(ENABLE_UPS_FALLBACK_FROM_UPS_DAP_FOR_BLACKLISTED_ADDRESSES_260512)
        val enableUsaToInternationalUpsDap = settings.get(input.brandToken, ENABLE_UPS_DAP_USA_TO_INTERNATIONAL_260609)

        val carrierAccounts = shipWithFaireService.getApplicableCarrierAccounts(
            apiVendor = ShippingApiVendor.EASYPOST,
            fromAddressToken = fromAddressToken,
            fromCountry = fromCountry,
            toCountry = toCountry,
            parcels = input.parcels,
        )
            .filter { carrierAccount ->
                shouldIncludeNonUpsDapAccount(
                    carrierAccount = carrierAccount,
                    fromCountry = fromCountry,
                    toCountry = toCountry,
                    fromAddressToken = fromAddressToken,
                    enableUsaToInternationalUpsDap = enableUsaToInternationalUpsDap,
                    shouldFilterRegularUpsAfterUpsDapRates = shouldFilterRegularUpsAfterUpsDapRates,
                )
            }

        return shippingRateService.getShippingRates(
            validatedAddresses = input.validatedAddresses,
            customsItemData = input.customsItemData,
            parcels = input.parcels,
            brandCurrency = input.brandCurrency,
            invoiceNumber = input.invoiceNumber,
            isReturn = false,
            shippingPreferences = input.shippingPreferences,
            containsAlcohol = input.containsAlcohol,
            brandToken = input.brandToken,
            carriers = carrierAccounts,
            orderContext = input.orderContext,
            userType = EasyPostUserType.PARENT_USER,
        )
    }

    private fun shouldIncludeNonUpsDapAccount(
        carrierAccount: ShipWithFaireCarrierAccount,
        fromCountry: ISO3166Alpha3,
        toCountry: ISO3166Alpha3?,
        fromAddressToken: Token<ADDRESS>?,
        enableUsaToInternationalUpsDap: Boolean,
        shouldFilterRegularUpsAfterUpsDapRates: Boolean,
    ): Boolean {
        if (
            !UpsDapCorridorEligibility.isEligible(fromCountry, toCountry, enableUsaToInternationalUpsDap) ||
            fromAddressToken == null
        ) {
            return true
        }
        if (shouldFilterRegularUpsAfterUpsDapRates) {
            return true
        }
        // For UPS DAP-eligible shipments, filter out UPS carrier accounts since they need to be replaced by
        // UPS DAP accounts.
        val isNotUps = ShipmentCarrier.fromEasyPostString(carrierAccount.carrier) !in listOf(UPS, UPS_SUREPOST)
        return isNotUps || USA !in carrierAccount.allowedFromCountries
    }
}
