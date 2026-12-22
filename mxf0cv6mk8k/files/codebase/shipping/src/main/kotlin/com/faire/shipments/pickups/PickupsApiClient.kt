package com.faire.shipments.pickups

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.proto.data.Address
import com.faire.proto.data.FaireMoney
import com.faire.proto.shipping.api.GetShipmentPickupScheduleOptionsResponse
import com.faire.proto.shipping.api.ShipmentPickupCancellationInfo
import com.faire.proto.shipping.api.ShipmentPickupCustomerInfo
import com.faire.proto.shipping.api.ShipmentPickupInfo
import com.faire.proto.shipping.api.ShipmentPickupItem
import com.faire.proto.shipping.api.ShipmentPickupLocation
import com.faire.proto.shipping.api.ShipmentPickupRate
import com.faire.proto.shipping.api.ShipmentPickupWindow
import org.joda.time.DateTime
import org.joda.time.DateTimeZone

internal interface PickupsApiClient {

    fun getPickupRate(
        pickupLocation: ShipmentPickupLocation,
        pickupWindow: ShipmentPickupWindow?,
        pickupCarrierService: String? = null,
        brandToken: Token<TokenType.BRAND>? = null,
    ): ShipmentPickupRate

    fun createPickup(
        pickupLocation: ShipmentPickupLocation,
        pickupWindow: ShipmentPickupWindow?,
        pickupItems: List<ShipmentPickupItem>,
        customValues: FaireMoney? = null,
        pickupCustomerInfo: ShipmentPickupCustomerInfo,
        brandOrderToken: Token<TokenType.BRAND_ORDER>,
        brandToken: Token<TokenType.BRAND>? = null,
        shipmentTokens: List<Token<TokenType.SHIPMENT>>,
    ): ShipmentPickupInfo

    fun getPickupScheduleOptions(
        pickupAddress: Address,
        pickupCarrierService: String?,
        destinationCountryCode: String?,
        dispatchDates: List<String>,
    ): GetShipmentPickupScheduleOptionsResponse {
        return GetShipmentPickupScheduleOptionsResponse(isSupported = false)
    }

    fun cancelPickup(
        vendorPickupId: String,
        pickupCountry: Country,
        brandOrderToken: Token<TokenType.BRAND_ORDER>,
        brandToken: Token<TokenType.BRAND>,
        shipmentTokens: List<Token<TokenType.SHIPMENT>>,
        earliestPickupAt: DateTime,
        timeZone: DateTimeZone,
    ): ShipmentPickupCancellationInfo
}
