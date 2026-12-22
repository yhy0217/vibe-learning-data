package com.faire.ship_with_faire

import com.faire.proto.data.ShipWithFaireAvailabilityServicesOverride.CarrierServiceOverride

object CarrierServiceOverrideUtils {
    fun carrierAndServiceToCarrierServiceOverride(
        carrier: String,
        service: String,
    ): CarrierServiceOverride {
        val uppercaseCarrier = carrier.uppercase()
        return when {
            uppercaseCarrier == "FEDEX" && service == "FEDEX_2_DAY" -> CarrierServiceOverride.FEDEX_2ND_DAY
            uppercaseCarrier in listOf("UPS", "UPSDAPPLATFORM") && service == "2ndDayAir" ->
                CarrierServiceOverride.UPS_2ND_DAY
            uppercaseCarrier == "USPS" && service == "Priority" -> CarrierServiceOverride.USPS_PRIORITY
            else -> CarrierServiceOverride.CARRIER_SERVICE_OVERRIDE_UNKNOWN
        }
    }

    fun carrierServiceOverrideToCarrierAndService(
        carrierServiceOverride: CarrierServiceOverride,
    ): CarrierAndService {
        return when (carrierServiceOverride) {
            CarrierServiceOverride.FEDEX_2ND_DAY -> CarrierAndService("FEDEX", "FEDEX_2_DAY")
            CarrierServiceOverride.UPS_2ND_DAY -> CarrierAndService("UPS", "2ndDayAir")
            CarrierServiceOverride.USPS_PRIORITY -> CarrierAndService("USPS", "Priority")
            CarrierServiceOverride.CARRIER_SERVICE_OVERRIDE_UNKNOWN ->
                throw IllegalArgumentException("Cannot create override availability for UNKNOWN carrier service")
        }
    }

    data class CarrierAndService(
        val carrier: String,
        val service: String,
    )
}
