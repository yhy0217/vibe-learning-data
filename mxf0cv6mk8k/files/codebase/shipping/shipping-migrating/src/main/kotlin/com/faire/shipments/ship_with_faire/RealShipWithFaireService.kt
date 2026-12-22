package com.faire.shipments.ship_with_faire

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.filterIf
import com.faire.common.runIf
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.shipping.CarrierInfo
import com.faire.proto.shipping.Parcel
import com.faire.proto.shipping.ShipWithFaireCarrierAccount
import com.faire.settings.Settings
import com.faire.settings.ShipWithFaireSetting.SHIP_WITH_FAIRE_CARRIER_ACCOUNTS
import com.faire.settings.ShipWithFaireSetting.SHIP_WITH_FAIRE_CARRIER_INFOS
import com.faire.shipments.CoreShipmentSetting.ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207
import com.faire.shipments.CoreShipmentSetting.ENABLE_UPS_DAP_USA_TO_INTERNATIONAL_260609
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ups_dap.CoreShipmentSetting.ENABLE_UPS_FALLBACK_FROM_UPS_DAP_FOR_BLACKLISTED_ADDRESSES_260512
import com.faire.shipments.ups_dap.UpsDapCarrierAccountBlacklistChecker
import com.faire.shipments.ups_dap.UpsDapCorridorEligibility
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
class RealShipWithFaireService @Inject internal constructor(
    private val settings: Settings,
    private val upsDapCarrierAccountBlacklistChecker: UpsDapCarrierAccountBlacklistChecker,
) : ShipWithFaireService {

    override fun availableCarriers(
        fromAddressToken: Token<ADDRESS>?,
        fromCountry: ISO3166Alpha3,
        toCountry: ISO3166Alpha3,
        isInternal: Boolean,
        brandToken: Token<BRAND>,
        parcels: List<Parcel>?,
        hasRegularUpsRates: Boolean,
    ): List<CarrierInfo> {
        val applicableCarrierAccounts = getApplicableCarrierAccounts(
            apiVendor = ShippingApiVendor.EASYPOST,
            fromAddressToken = fromAddressToken,
            fromCountry = fromCountry,
            toCountry = toCountry,
            isInternal = isInternal,
        )
        val carrierInfoList = mutableListOf<CarrierInfo>()
        val unknownCarriers = mutableSetOf<String>()
        for (carrierAccount in applicableCarrierAccounts) {
            val carrierInfo = getCarrierInfo(carrierAccount)
            if (carrierInfo != null) {
                carrierInfoList.add(carrierInfo)
            } else {
                unknownCarriers.add(carrierAccount.carrier!!)
            }
        }
        if (unknownCarriers.isNotEmpty()) {
            logger.warn("Unable to retrieve CarrierInfo for $unknownCarriers, update SHIP_WITH_FAIRE_CARRIER_INFOS")
        }
        return maybeOverrideUpsCarrierNameForDap(
            carrierInfoList = carrierInfoList,
            fromAddressToken = fromAddressToken,
            fromCountry = fromCountry,
            toCountry = toCountry,
            brandToken = brandToken,
            hasRegularUpsRates = hasRegularUpsRates,
        )
    }

    /**
     * When UPS DAP is enabled for a brand and the shipment is on an eligible USA-origin corridor, EasyPost returns rates
     * under carrier name "UPSDAPPLATFORM" instead of "UPS". Override the CarrierInfo.carrierName
     * so the downstream rate filter in [RealShipWithFaireRateFilterer] matches those rates against
     * the UPS service allowlist.
     */
    private fun maybeOverrideUpsCarrierNameForDap(
        carrierInfoList: List<CarrierInfo>,
        fromAddressToken: Token<ADDRESS>?,
        fromCountry: ISO3166Alpha3,
        toCountry: ISO3166Alpha3,
        brandToken: Token<BRAND>,
        hasRegularUpsRates: Boolean,
    ): List<CarrierInfo> {
        val enableUsaToInternationalUpsDap = settings.get(brandToken, ENABLE_UPS_DAP_USA_TO_INTERNATIONAL_260609)
        if (!UpsDapCorridorEligibility.isEligible(fromCountry, toCountry, enableUsaToInternationalUpsDap)) {
            return carrierInfoList
        }
        if (!settings.get(brandToken, ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207)) return carrierInfoList
        if (
            shouldUseRegularUpsCarrierInfoForDelayedUpsDapFallback(hasRegularUpsRates) ||
            isUpsDapCarrierAccountCreationBlacklisted(brandToken, fromAddressToken)
        ) {
            return carrierInfoList
        }

        val upsDapEasyPostName = ShipmentCarrier.UPS_DAP.easyPostName
        val upsDapBackendName = ShipmentCarrier.UPS_DAP.toClientString()
        return carrierInfoList.map { carrierInfo ->
            if (carrierInfo.carrierName.equals(ShipmentCarrier.UPS.easyPostName, ignoreCase = true)) {
                carrierInfo.copy(
                    carrierName = upsDapEasyPostName,
                    easyPostName = upsDapEasyPostName,
                    backendName = upsDapBackendName,
                    availableServices = carrierInfo.availableServices.map { service ->
                        service.copy(carrierName = upsDapEasyPostName)
                    },
                )
            } else {
                carrierInfo
            }
        }
    }

    private fun shouldUseRegularUpsCarrierInfoForDelayedUpsDapFallback(
        hasRegularUpsRates: Boolean,
    ): Boolean {
        return hasRegularUpsRates && settings.get(ENABLE_UPS_FALLBACK_FROM_UPS_DAP_FOR_BLACKLISTED_ADDRESSES_260512)
    }

    private fun isUpsDapCarrierAccountCreationBlacklisted(
        brandToken: Token<BRAND>,
        fromAddressToken: Token<ADDRESS>?,
    ): Boolean {
        return fromAddressToken?.let { addressToken ->
            upsDapCarrierAccountBlacklistChecker.isCarrierAccountCreationBlacklisted(
                brandToken = brandToken,
                addressToken = addressToken,
            )
        } ?: false
    }

    private fun getCarrierInfo(swfCarrierAccount: ShipWithFaireCarrierAccount): CarrierInfo? {
        val carrier = swfCarrierAccount.carrier!!
        val carrierInfo = settings.get(SHIP_WITH_FAIRE_CARRIER_INFOS)
            .firstOrNull { it.matches(carrier) } ?: return null

        val presetParcels = carrierInfo.presetParcels
            .filter { it.predefinedPackageId in swfCarrierAccount.presetParcels }
        val availableServices = carrierInfo.availableServices
            .filter { it.serviceId in swfCarrierAccount.availableServices }
        val signatureVerificationCost = swfCarrierAccount.signatureVerificationCost

        return carrierInfo.copy(
            availableServices = availableServices,
            presetParcels = presetParcels,
            signatureVerificationCost = signatureVerificationCost,
        )
    }

    override fun getApplicableCarrierAccounts(
        apiVendor: ShippingApiVendor,
        fromAddressToken: Token<ADDRESS>?,
        fromCountry: ISO3166Alpha3,
        toCountry: ISO3166Alpha3,
        parcels: List<Parcel>?,
        isInternal: Boolean,
    ): List<ShipWithFaireCarrierAccount> {
        var shipWithFaireCarrierAccounts = settings.get(SHIP_WITH_FAIRE_CARRIER_ACCOUNTS)
        val parcelWithPredefinedPackageId = parcels?.find { parcel -> !parcel.predefinedPackageId.isNullOrBlank() }
        shipWithFaireCarrierAccounts = shipWithFaireCarrierAccounts.runIf(parcelWithPredefinedPackageId != null) {
            this.filter { carrierAccount ->
                carrierAccount.presetParcels.contains(parcelWithPredefinedPackageId!!.predefinedPackageId)
            }
        }

        if (shipWithFaireCarrierAccounts.isEmpty()) {
            return listOf()
        } else if (isInternal) {
            return shipWithFaireCarrierAccounts.asSequence()
                .filter { it.vendor == apiVendor }
                .filter { fromCountry in it.allowedFromCountries }
                .filter { it.supportsInternalShipments == true }
                .toList()
        }

        return filterCarrierAccounts(
            carrierAccounts = shipWithFaireCarrierAccounts,
            apiVendor = apiVendor,
            fromCountry = fromCountry,
            toCountry = toCountry,
        )
    }

    /**
     * Get carrier accounts using only the context of the country where it's being shipped from.
     */
    override fun getCarrierAccountsForFromCountry(
        fromAddressToken: Token<ADDRESS>?,
        fromCountry: ISO3166Alpha3,
    ): List<ShipWithFaireCarrierAccount> {
        val shipWithFaireCarrierAccounts = settings.get(SHIP_WITH_FAIRE_CARRIER_ACCOUNTS)
        val carrierAccounts = filterCarrierAccounts(
            carrierAccounts = shipWithFaireCarrierAccounts,
            apiVendor = ShippingApiVendor.EASYPOST,
            fromCountry = fromCountry,
            toCountry = null,
        )

        val carrierInfoList = settings.get(SHIP_WITH_FAIRE_CARRIER_INFOS)
        // Filter out carriers that don't exist in carrier info settings to keep consistent with availableCarriers results
        return carrierAccounts.filter { carrierAccount ->
            carrierInfoList.any { it.matches(carrierAccount.carrier!!) }
        }
    }

    private fun filterCarrierAccounts(
        carrierAccounts: List<ShipWithFaireCarrierAccount>,
        apiVendor: ShippingApiVendor,
        fromCountry: ISO3166Alpha3,
        toCountry: ISO3166Alpha3?,
    ): List<ShipWithFaireCarrierAccount> {
        return carrierAccounts.asSequence()
            .filter { it.vendor == apiVendor }
            .filter { it.allowedFromCountries.isEmpty() || fromCountry in it.allowedFromCountries }
            .filterIf(toCountry != null) { carrierAccount ->
                // If shipping domestic, only check for domestic shipping support
                if (fromCountry == toCountry) {
                    carrierAccount.supportsDomesticShipments == true
                } else {
                    carrierAccount.supportsCrossBorderShipments == true
                }
            }
            .toList()
    }
}

internal fun CarrierInfo.matches(carrier: String): Boolean {
    return carrierName.equals(carrier, ignoreCase = true) ||
        easyPostName.equals(carrier, ignoreCase = true) ||
        backendName.equals(carrier, ignoreCase = true) ||
        displayName.equals(carrier, ignoreCase = true)
}
