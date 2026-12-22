package com.faire.shipments.service

import com.faire.address.Country
import com.faire.api.ApiException.Companion.badRequest
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.protos.isCanaryIslands
import com.faire.proto.data.Address
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.shipping.CarrierInfo
import com.faire.proto.shipping.Parcel
import com.faire.proto.shipping.ShipWithFaireCarrierAccount
import com.faire.proto.shipping.api.GetBrandShippingOptionSummaryResponse
import com.faire.proto.shipping.api.GetShippingOptionsResponse.ShipWithFaireOption
import com.faire.proto.shipping.api.GetShippingOptionsResponse.ShippingOptionUnavailableReason.NOT_AVAILABLE_FOR_DOMESTIC
import com.faire.proto.shipping.api.GetShippingOptionsResponse.ShippingOptionUnavailableReason.NOT_AVAILABLE_FOR_FROM_ADDRESS
import com.faire.proto.shipping.api.GetShippingOptionsResponse.ShippingOptionUnavailableReason.NOT_AVAILABLE_FOR_TO_ADDRESS
import com.faire.settings.Settings
import com.faire.settings.ShipWithFaireSetting.SHIP_WITH_FAIRE_ENABLED_FROM_COUNTRIES
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.addresses.data.ValidatedAddresses
import com.faire.shipments.ship_with_faire.ShipWithFaireService
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RealShippingOptionsService @Inject constructor(
    private val settings: Settings,
    private val shipWithFaireService: ShipWithFaireService,
) : ShippingOptionsService {

    override fun getShipWithFaireOption(
        brandToken: Token<BRAND>,
        validatedAddresses: ValidatedAddresses,
        isInternalShipment: Boolean,
        parcels: List<Parcel>?,
        hasRegularUpsRates: Boolean,
    ): ShipWithFaireOption {
        val shipFromAddress = validatedAddresses.fromAddress.address
        val shipToAddress = validatedAddresses.toAddress.address
        return getShipWithFaireOption(
            ShipWithFaireOptionData(
                brandToken = brandToken,
                shipFromAddress = shipFromAddress,
                shipFromCountry = Country.from(shipFromAddress.country)!!.iso3166alpha3,
                shipToAddress = shipToAddress,
                shipToCountry = Country.from(shipToAddress.country)?.iso3166alpha3,
                isBrandInternal = isInternalShipment,
            ),
            parcels = parcels,
            hasRegularUpsRates = hasRegularUpsRates,
        )
    }

    override fun getShipWithFaireOption(
        shipWithFaireData: ShipWithFaireOptionData,
        parcels: List<Parcel>?,
        hasRegularUpsRates: Boolean,
    ): ShipWithFaireOption {
        val shipWithFaireCountries = settings.get(SHIP_WITH_FAIRE_ENABLED_FROM_COUNTRIES)

        val isDomestic = shipWithFaireData.shipFromCountry == shipWithFaireData.shipToCountry
        val availableCarriers = shipWithFaireService.availableCarriers(
            fromAddressToken = shipWithFaireData.shipFromAddress?.token?.toToken(),
            fromCountry = shipWithFaireData.shipFromCountry,
            toCountry = shipWithFaireData.shipToCountry!!,
            isInternal = shipWithFaireData.isBrandInternal,
            brandToken = shipWithFaireData.brandToken,
            parcels = parcels,
            hasRegularUpsRates = hasRegularUpsRates,
        )
        val isShipWithFaireCountry = shipWithFaireCountries.contains(shipWithFaireData.shipFromCountry)

        var availableSwfCarriers = maybeFilterUpsFromCarrierInfo(
            shipFromAddress = shipWithFaireData.shipFromAddress,
            availableCarriers = availableCarriers,
        )
        availableSwfCarriers = maybeFilterSendleFromCarrierInfo(
            shipFromAddress = shipWithFaireData.shipFromAddress,
            shipToAddress = shipWithFaireData.shipToAddress,
            availableCarriers = availableSwfCarriers,
        )

        return when {
            !isShipWithFaireCountry -> ShipWithFaireOption(
                unavailableReason = NOT_AVAILABLE_FOR_FROM_ADDRESS,
            )
            isDomestic && availableCarriers.isEmpty() -> ShipWithFaireOption(
                unavailableReason = NOT_AVAILABLE_FOR_DOMESTIC,
            )
            availableCarriers.isEmpty() -> ShipWithFaireOption(
                unavailableReason = NOT_AVAILABLE_FOR_TO_ADDRESS,
            )
            else -> ShipWithFaireOption(
                availableCarriers = availableSwfCarriers,
            )
        }
    }

    override fun getBrandShippingOptionSummary(shipWithFaireData: ShipWithFaireOptionData): GetBrandShippingOptionSummaryResponse {
        // Internal brand handling is out of the scope for this summary since it's only intended for CX
        if (shipWithFaireData.isBrandInternal) {
            throw badRequest("Cannot provide shipping option summary for internal brands")
        }

        val availableCarriers = getAvailableCarriersForFromCountry(
            shipFromCountry = shipWithFaireData.shipFromCountry,
            shipFromAddress = shipWithFaireData.shipFromAddress,
        )

        return GetBrandShippingOptionSummaryResponse(
            hasShipOnYourOwn = true,
            hasShipWithFaireDomestic = availableCarriers.any { it.supportsDomesticShipments == true },
            hasShipWithFaireCrossBorder = availableCarriers.any { it.supportsCrossBorderShipments == true },
        )
    }

    private fun getAvailableCarriersForFromCountry(
        shipFromCountry: ISO3166Alpha3,
        shipFromAddress: Address?,
    ): List<ShipWithFaireCarrierAccount> {
        val shipWithFaireCountries = settings.get(SHIP_WITH_FAIRE_ENABLED_FROM_COUNTRIES)
        val isShipWithFaireCountry = shipWithFaireCountries.contains(shipFromCountry)

        return if (!isShipWithFaireCountry) {
            listOf()
        } else {
            val shipFromAddressToken = shipFromAddress?.token?.toToken<TokenType.ADDRESS>()
            val carrierAccounts = shipWithFaireService.getCarrierAccountsForFromCountry(shipFromAddressToken, shipFromCountry)
            maybeFilterUpsFromCarrierAccounts(shipFromAddress = shipFromAddress, availableCarriers = carrierAccounts)
        }
    }

    // TODO (mbriggs): Remove this function once UPS fixes bug on their end; see FD-106245
    private fun maybeFilterUpsFromCarrierInfo(
        shipFromAddress: Address?,
        availableCarriers: List<CarrierInfo>,
    ): List<CarrierInfo> {
        return if (shouldFilterUps(shipFromAddress)) {
            availableCarriers.filter { it.carrierName?.isEqualToCarrier(ShipmentCarrier.UPS.easyPostName) == false }
        } else {
            availableCarriers
        }
    }

    // TODO (mbriggs): Remove this function once UPS fixes bug on their end; see FD-106245
    private fun maybeFilterUpsFromCarrierAccounts(
        shipFromAddress: Address?,
        availableCarriers: List<ShipWithFaireCarrierAccount>,
    ): List<ShipWithFaireCarrierAccount> {
        return if (shouldFilterUps(shipFromAddress)) {
            availableCarriers.filter { it.carrier?.isEqualToCarrier(ShipmentCarrier.UPS.easyPostName) == false }
        } else {
            availableCarriers
        }
    }

    // Sendle is only used for domestic shipments within Australia. It will fail if the ship from or ship to address
    // does not have a state or province.
    private fun maybeFilterSendleFromCarrierInfo(
        shipFromAddress: Address?,
        shipToAddress: Address?,
        availableCarriers: List<CarrierInfo>,
    ): List<CarrierInfo> {
        val shipToCountry = Country.from(shipToAddress?.country)
        val shipFromCountry = Country.from(shipFromAddress?.country)
        if (shipToCountry != Country.AUS || shipFromCountry != Country.AUS) {
            return availableCarriers
        }

        if (shipToAddress?.stateOrProvince == null || shipFromAddress?.stateOrProvince == null) {
            return availableCarriers.filter { it.carrierName?.isEqualToCarrier(ShipmentCarrier.SENDLE.easyPostName) == false }
        }
        return availableCarriers
    }

    private fun shouldFilterUps(shipFromAddress: Address?): Boolean {
        return shipFromAddress.isCanaryIslands()
    }
}
