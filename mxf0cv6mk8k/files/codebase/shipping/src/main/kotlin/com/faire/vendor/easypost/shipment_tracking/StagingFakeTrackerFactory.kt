package com.faire.vendor.easypost.shipment_tracking

import com.faire.core.env.Env
import com.faire.core.time.Clock
import com.faire.proto.data.Shipment.TrackingStatus
import com.faire.proto.shipping.api.ShipmentTracker
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrierDetail
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingDetail
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingLocation
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.toShipmentTrackingCarrier
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.joda.time.format.DateTimeFormat
import java.security.MessageDigest

private const val FAKE_TRACKER_ID_PREFIX = "trk_fake_"
private const val FAKE_TRACKER_ID_SEPARATOR = '_'
private const val FAKE_TRACKER_ID_LENGTH = 36
private const val FAKE_TRACKER_ID_HASH_INPUT_SEPARATOR = ":"
private const val FAKE_TRACKING_URL = "https://www.faire.com"
private const val FAKE_CARRIER_SERVICE = "Standard"
private const val HOURS_BETWEEN_EVENTS = 12

private val RFC_3339_UTC_FORMATTER = DateTimeFormat.forPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZoneUTC()

private data class FakeTrackingEvent(val status: TrackingStatus, val message: String)

private val infoReceived = FakeTrackingEvent(TrackingStatus.PRE_TRANSIT, "Shipment information received")
private val pickedUp = FakeTrackingEvent(TrackingStatus.IN_TRANSIT, "Picked up")
private val arrivedAtTerminal = FakeTrackingEvent(TrackingStatus.IN_TRANSIT, "Arrived at terminal")
private val outForDelivery = FakeTrackingEvent(TrackingStatus.OUT_FOR_DELIVERY, "Out for delivery")

private val eventHistories = mapOf(
    TrackingStatus.PRE_TRANSIT to listOf(infoReceived),
    TrackingStatus.IN_TRANSIT to listOf(infoReceived, pickedUp, arrivedAtTerminal),
    TrackingStatus.OUT_FOR_DELIVERY to listOf(infoReceived, pickedUp, arrivedAtTerminal, outForDelivery),
    TrackingStatus.DELIVERED to listOf(
        infoReceived,
        pickedUp,
        arrivedAtTerminal,
        outForDelivery,
        FakeTrackingEvent(TrackingStatus.DELIVERED, "Delivered"),
    ),
    TrackingStatus.AVAILABLE_FOR_PICKUP to listOf(
        infoReceived,
        pickedUp,
        arrivedAtTerminal,
        FakeTrackingEvent(TrackingStatus.AVAILABLE_FOR_PICKUP, "Available for pickup at terminal"),
    ),
    TrackingStatus.RETURN_TO_SENDER to listOf(
        infoReceived,
        pickedUp,
        arrivedAtTerminal,
        outForDelivery,
        FakeTrackingEvent(TrackingStatus.RETURN_TO_SENDER, "Returned to shipper"),
    ),
    TrackingStatus.FAILURE to listOf(
        infoReceived,
        pickedUp,
        arrivedAtTerminal,
        FakeTrackingEvent(TrackingStatus.FAILURE, "Delivery exception"),
    ),
    TrackingStatus.CANCELLED to listOf(
        infoReceived,
        FakeTrackingEvent(TrackingStatus.CANCELLED, "Shipment cancelled"),
    ),
)

private val initialDeliveryAttemptStatuses = setOf(TrackingStatus.DELIVERED, TrackingStatus.RETURN_TO_SENDER)

@Singleton
internal class StagingFakeTrackerFactory @Inject constructor(
    private val env: Env,
    private val clock: Clock,
) {
    fun createForTrackingCode(
        trackingCode: String,
        carrier: ShipmentCarrier?,
        shipmentToken: String?,
    ): ShipmentTracker? {
        val status = StagingTrackerStatusKeywords.resolveStatus(trackingCode) ?: return null
        return buildTracker(
            trackingCode = trackingCode,
            vendorTrackerId = toFakeTrackerId(trackingCode, shipmentToken, status),
            carrier = carrier?.toShipmentTrackingCarrier(),
            lastEventAt = clock.currentDateTime(),
        )
    }

    fun rebuildFromStoredTracker(
        vendorTrackerId: String,
        trackingCode: String,
        carrier: ShipmentTrackingCarrier,
        createdAt: DateTime,
    ): ShipmentTracker? {
        if (!isFakeTrackerId(vendorTrackerId)) return null
        return buildTracker(
            trackingCode = trackingCode,
            vendorTrackerId = vendorTrackerId,
            carrier = carrier,
            lastEventAt = createdAt,
        )
    }

    fun isFakeTrackerId(vendorTrackerId: String): Boolean {
        return env.isStagingOrPrerelease && vendorTrackerId.startsWith(FAKE_TRACKER_ID_PREFIX)
    }

    private fun buildTracker(
        trackingCode: String,
        vendorTrackerId: String,
        carrier: ShipmentTrackingCarrier?,
        lastEventAt: DateTime,
    ): ShipmentTracker? {
        if (!env.isStagingOrPrerelease) return null
        val status = StagingTrackerStatusKeywords.resolveStatus(trackingCode) ?: return null
        val history = eventHistories.getValue(status)
        val lastEventAtUtc = lastEventAt.withZone(DateTimeZone.UTC)
        val eventTimes = history.indices.map { index ->
            lastEventAtUtc.minusHours((history.lastIndex - index) * HOURS_BETWEEN_EVENTS)
        }
        val trackingSource = ShipmentCarrier.fromShipmentTrackingCarrier(carrier)?.easyPostName
        val initialDeliveryAttemptAt = history
            .indexOfLast { it.status == TrackingStatus.OUT_FOR_DELIVERY }
            .takeIf { status in initialDeliveryAttemptStatuses && it >= 0 }
            ?.let { outForDeliveryIndex ->
                if (status == TrackingStatus.DELIVERED) eventTimes.last() else eventTimes[outForDeliveryIndex]
            }

        return ShipmentTracker(
            trackingCode = trackingCode,
            carrier = carrier ?: ShipmentTrackingCarrier.SHIPMENT_TRACKING_CARRIER_UNKNOWN,
            vendor = ShipmentTrackingVendor.EASY_POST,
            vendorTrackerId = vendorTrackerId,
            status = status,
            estimatedDeliveryDate = estimatedDeliveryAt(status, lastEventAtUtc)?.let(RFC_3339_UTC_FORMATTER::print),
            trackingUrl = FAKE_TRACKING_URL,
            carrierDetail = ShipmentTrackingCarrierDetail(
                service = FAKE_CARRIER_SERVICE,
                initialDeliveryAttempt = initialDeliveryAttemptAt?.let(RFC_3339_UTC_FORMATTER::print),
            ),
            trackingDetails = history.mapIndexed { index, event ->
                ShipmentTrackingDetail(
                    message = event.message,
                    status = event.status,
                    updatedAt = RFC_3339_UTC_FORMATTER.print(eventTimes[index]),
                    trackingSource = trackingSource,
                    location = ShipmentTrackingLocation(),
                )
            },
        )
    }

    private fun estimatedDeliveryAt(status: TrackingStatus, lastEventAt: DateTime): DateTime? {
        return when (status) {
            TrackingStatus.IN_TRANSIT -> lastEventAt.plusDays(2)
            TrackingStatus.OUT_FOR_DELIVERY -> lastEventAt.withTime(23, 59, 0, 0)
            TrackingStatus.AVAILABLE_FOR_PICKUP,
            TrackingStatus.FAILURE,
            TrackingStatus.RETURN_TO_SENDER,
            -> lastEventAt.plusDays(1)
            TrackingStatus.UNDEFINED,
            TrackingStatus.UNKNOWN,
            TrackingStatus.PRE_TRANSIT,
            TrackingStatus.DELIVERED,
            TrackingStatus.CANCELLED,
            TrackingStatus.ERROR,
            -> null
        }
    }

    private fun toFakeTrackerId(trackingCode: String, shipmentToken: String?, status: TrackingStatus): String {
        val idPrefix = "$FAKE_TRACKER_ID_PREFIX%02d$FAKE_TRACKER_ID_SEPARATOR".format(status.value)
        val hashInput = listOfNotNull(shipmentToken, trackingCode).joinToString(FAKE_TRACKER_ID_HASH_INPUT_SEPARATOR)
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(hashInput.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return idPrefix + hash.take(FAKE_TRACKER_ID_LENGTH - idPrefix.length)
    }
}
