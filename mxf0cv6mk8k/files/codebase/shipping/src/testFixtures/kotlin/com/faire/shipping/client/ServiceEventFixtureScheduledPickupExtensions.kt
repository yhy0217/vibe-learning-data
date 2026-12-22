@file:TagProductArea(ProductArea.SHIPPING)

package com.faire.shipping.client

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.SCHEDULED_PICKUP
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.easypost.EasyPostPickup
import com.faire.proto.shipping.ScheduledPickupShipment.PickupState
import com.faire.proto.shipping.api.ShipmentPickupLocation.PickupPoint
import com.faire.shipments.ScheduledPickupEvent
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

private val SCHEDULED_PICKUP_EVENTS by ServiceEventFixture.eventIdentifier<Token<SCHEDULED_PICKUP>, ScheduledPickupEvent>()

fun ServiceEventFixture.createScheduledPickup(
    addressToken: Token<ADDRESS>,
    token: Token<SCHEDULED_PICKUP> = tokenGenerator.generateToken(SCHEDULED_PICKUP),
    state: PickupState = PickupState.SCHEDULED,
    currency: CurrencyUnit = CurrencyUnit.USD,
    status: EasyPostPickup.Status? = null,
    vendorName: String? = null,
    vendorPickupId: String? = null,
    easyPostId: String? = null,
    costCents: Long? = null,
    earliestLocalPickupAt: String? = null,
    latestLocalPickupAt: String? = null,
    cutoffPickupAt: String? = null,
    earliestPickupAt: DateTime? = null,
    latestPickupAt: DateTime? = null,
    timeZone: String? = null,
    pickupPoint: PickupPoint? = null,
    apiResponse: String? = null,
    retailerToken: Token<RETAILER>? = null,
    brandToken: Token<BRAND>? = null,
    shipmentToken: Token<SHIPMENT>? = null,
    createdAt: DateTime? = null,
): ScheduledPickupEvent = createEvent(SCHEDULED_PICKUP_EVENTS, token) {
    ScheduledPickupEvent(
        token = token,
        version = 1L,
        state = state,
        addressToken = addressToken,
        currency = currency.code,
        status = status,
        vendorName = vendorName,
        vendorPickupId = vendorPickupId,
        easyPostId = easyPostId,
        costCents = costCents,
        earliestLocalPickupAt = earliestLocalPickupAt,
        latestLocalPickupAt = latestLocalPickupAt,
        cutoffPickupAt = cutoffPickupAt,
        earliestPickupAt = earliestPickupAt,
        latestPickupAt = latestPickupAt,
        timeZone = timeZone,
        pickupPoint = pickupPoint,
        apiResponse = apiResponse,
        retailerToken = retailerToken,
        brandToken = brandToken,
        shipmentToken = shipmentToken,
        createdAt = createdAt,
    )
}

fun ServiceEventFixture.cancelScheduledPickup(token: Token<SCHEDULED_PICKUP>): ScheduledPickupEvent =
    updateEvent(SCHEDULED_PICKUP_EVENTS, token) { it.copy(state = PickupState.CANCELLED) }

fun ServiceEventFixture.getScheduledPickupEvents(): Collection<ScheduledPickupEvent> =
    getEvents(SCHEDULED_PICKUP_EVENTS)

fun ServiceEventFixture.getScheduledPickupEvent(token: Token<SCHEDULED_PICKUP>): ScheduledPickupEvent =
    getEvent(SCHEDULED_PICKUP_EVENTS, token)
