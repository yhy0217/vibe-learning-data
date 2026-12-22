package com.faire.shipments.pickups

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.proto.data.Address
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ScheduledPickup
import com.faire.proto.easypost.EasyPostAddress
import com.faire.proto.shipping.api.GetShipmentPickupScheduleOptionsResponse
import com.faire.proto.shipping.api.ShipmentPickupCarrier
import com.faire.proto.shipping.api.ShipmentPickupCustomerInfo
import com.faire.proto.shipping.api.ShipmentPickupInfo
import com.faire.proto.shipping.api.ShipmentPickupItem
import com.faire.proto.shipping.api.ShipmentPickupLocation
import com.faire.proto.shipping.api.ShipmentPickupRate
import com.faire.proto.shipping.api.ShipmentPickupWindow
import com.faire.shipments.ShipmentCarrier
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

internal interface ScheduledPickupService {
    fun getOrCreateScheduledPickup(
        retailerToken: Token<TokenType.RETAILER>,
        shipmentToken: Token<TokenType.SHIPMENT>?,
        easyPostSenderAddress: EasyPostAddress,
        senderAddressToken: Token<TokenType.ADDRESS>,
        earliestLocalPickupAt: String,
        latestLocalPickupAt: String,
        earliestPickupAt: DateTime?,
        latestPickupAt: DateTime?,
    ): ScheduledPickup

    fun getPickupRate(
        brandToken: Token<TokenType.BRAND>?,
        pickupAddress: Address,
        pickupCarrier: ShipmentPickupCarrier,
        pickupCarrierService: String?,
        pickupLocation: ShipmentPickupLocation,
        pickupWindow: ShipmentPickupWindow?,
        brandCurrency: CurrencyUnit,
    ): ShipmentPickupRate

    fun getPickupScheduleOptions(
        pickupAddress: Address,
        pickupCarrier: ShipmentPickupCarrier,
        pickupCarrierService: String?,
        destinationCountryCode: String?,
        dispatchDates: List<String>,
    ): GetShipmentPickupScheduleOptionsResponse

    fun getPickupAvailability(
        retailerToken: Token<TokenType.RETAILER>,
        carrier: ShipmentCarrier,
        postalCode: String,
    ): PickupAvailabilityData

    fun getUpcomingPickup(
        brandToken: Token<TokenType.BRAND>,
        addressToken: Token<TokenType.ADDRESS>,
        pickupCarrier: ShipmentPickupCarrier,
        pickupCarrierService: String?,
    ): ShipmentPickupInfo?

    fun createPickup(
        brandOrderToken: Token<TokenType.BRAND_ORDER>,
        brandToken: Token<TokenType.BRAND>,
        shipmentTokens: List<Token<TokenType.SHIPMENT>>,
        pickupAddress: Address,
        pickupCarrier: ShipmentPickupCarrier,
        pickupLocation: ShipmentPickupLocation,
        pickupWindow: ShipmentPickupWindow,
        pickupItems: List<ShipmentPickupItem>?,
        pickupCustomerInfo: ShipmentPickupCustomerInfo?,
        customsValue: FaireMoney?,
        brandCurrency: CurrencyUnit,
    ): ShipmentPickupInfo

    fun cancelPickup(
        brandOrderToken: Token<TokenType.BRAND_ORDER>,
        brandToken: Token<TokenType.BRAND>,
        shipmentTokens: List<Token<TokenType.SHIPMENT>>,
        scheduledPickupToken: Token<TokenType.SCHEDULED_PICKUP>,
        shouldCancelEntirePickup: Boolean,
    ): Boolean

    fun cancelPickupsForCancelledShipments(
        brandOrderToken: Token<TokenType.BRAND_ORDER>,
        shipmentTokens: List<Token<TokenType.SHIPMENT>>,
    )

    data class PickupAvailabilityData(
        val isPostalCodeSupported: Boolean,
        val availablePickupDates: List<String>,
        val upcomingPickupDates: List<String>,
    )
}
