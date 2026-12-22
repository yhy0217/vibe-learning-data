package com.faire.vendor.easypost.shipment_tracking

import com.faire.core.env.Env
import com.faire.core.env.RealEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.proto.data.Shipment.TrackingStatus
import com.faire.proto.shipping.api.ShipmentTracker
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingLocation
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor
import com.faire.shipments.ShipmentCarrier
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

private const val IN_TRANSIT_PALLET_PRO = "PRO-IN_TRANSIT-123"
private const val SHIPMENT_TOKEN = "s_pallet1"
private const val OTHER_SHIPMENT_TOKEN = "s_pallet2"
private const val MAX_EASY_POST_TRACKER_ID_LENGTH = 36

@TagProductArea(ProductArea.SHIPPING)
internal class StagingFakeTrackerFactoryTest {
    private val now = DateTime(2026, 11, 18, 12, 0, DateTimeZone.forID("America/Toronto"))
    private val clock = mockk<Clock> {
        every { currentDateTime() } returns now
    }

    @ParameterizedTest
    @ValueSource(strings = [Env.STAGING2, Env.PRERELEASE])
    fun `createForTrackingCode builds a tracker in the named state for staging-like envs`(envName: String) {
        val tracker = create(IN_TRANSIT_PALLET_PRO, ShipmentCarrier.AAA_COOPER, envName = envName)

        assertThat(tracker).isNotNull()
        with(tracker!!) {
            assertThat(trackingCode).isEqualTo(IN_TRANSIT_PALLET_PRO)
            assertThat(status).isEqualTo(TrackingStatus.IN_TRANSIT)
            assertThat(carrier).isEqualTo(ShipmentTrackingCarrier.AAA_COOPER)
            assertThat(vendor).isEqualTo(ShipmentTrackingVendor.EASY_POST)
            assertThat(vendorShipmentId).isNull()
            assertThat(trackingUrl).isEqualTo("https://www.faire.com")
            assertThat(carrierDetail?.service).isEqualTo("Standard")
            assertThat(vendorTrackerId).hasSizeLessThanOrEqualTo(MAX_EASY_POST_TRACKER_ID_LENGTH)
        }
    }

    @Test
    fun `createForTrackingCode writes carrier-style tracking details oldest first in RFC 3339 UTC`() {
        val tracker = create(IN_TRANSIT_PALLET_PRO, ShipmentCarrier.AAA_COOPER)!!

        assertThat(tracker.trackingDetails.map { it.status }).containsExactly(
            TrackingStatus.PRE_TRANSIT,
            TrackingStatus.IN_TRANSIT,
            TrackingStatus.IN_TRANSIT,
        )
        assertThat(tracker.trackingDetails.map { it.message })
            .containsExactly("Shipment information received", "Picked up", "Arrived at terminal")
        assertThat(tracker.trackingDetails.map { it.updatedAt })
            .containsExactly("2026-11-17T17:00:00Z", "2026-11-18T05:00:00Z", "2026-11-18T17:00:00Z")
        assertThat(tracker.trackingDetails.map { it.trackingSource }).containsOnly("AAACooper")
        assertThat(tracker.trackingDetails.map { it.location }).containsOnly(ShipmentTrackingLocation())
    }

    @ParameterizedTest
    @CsvSource(
        "PRO-PRE_TRANSIT-1, PRE_TRANSIT",
        "PRO-IN_TRANSIT-1, PRE_TRANSIT IN_TRANSIT IN_TRANSIT",
        "PRO-OUT_FOR_DELIVERY-1, PRE_TRANSIT IN_TRANSIT IN_TRANSIT OUT_FOR_DELIVERY",
        "PRO-DELIVERED-1, PRE_TRANSIT IN_TRANSIT IN_TRANSIT OUT_FOR_DELIVERY DELIVERED",
        "PRO-AVAILABLE_FOR_PICKUP-1, PRE_TRANSIT IN_TRANSIT IN_TRANSIT AVAILABLE_FOR_PICKUP",
        "PRO-RETURN_TO_SENDER-1, PRE_TRANSIT IN_TRANSIT IN_TRANSIT OUT_FOR_DELIVERY RETURN_TO_SENDER",
        "PRO-FAILURE-1, PRE_TRANSIT IN_TRANSIT IN_TRANSIT FAILURE",
        "PRO-CANCELLED-1, PRE_TRANSIT CANCELLED",
    )
    fun `createForTrackingCode builds the status history for each state`(trackingCode: String, history: String) {
        val tracker = create(trackingCode, ShipmentCarrier.XPO)!!

        assertThat(tracker.trackingDetails.map { it.status!!.name }).containsExactlyElementsOf(history.split(" "))
        assertThat(tracker.status).isEqualTo(tracker.trackingDetails.last().status)
    }

    @ParameterizedTest
    @CsvSource(
        "PRO-IN_TRANSIT-1, 2026-11-20T17:00:00Z",
        "PRO-OUT_FOR_DELIVERY-1, 2026-11-18T23:59:00Z",
        "PRO-AVAILABLE_FOR_PICKUP-1, 2026-11-19T17:00:00Z",
        "PRO-FAILURE-1, 2026-11-19T17:00:00Z",
        "PRO-RETURN_TO_SENDER-1, 2026-11-19T17:00:00Z",
    )
    fun `createForTrackingCode sets an estimated delivery date for in-flight states`(
        trackingCode: String,
        expected: String,
    ) {
        val tracker = create(trackingCode, ShipmentCarrier.XPO)

        assertThat(tracker?.estimatedDeliveryDate).isEqualTo(expected)
    }

    @ParameterizedTest
    @ValueSource(strings = ["PRO-PRE_TRANSIT-1", "PRO-DELIVERED-1", "PRO-CANCELLED-1"])
    fun `createForTrackingCode leaves the estimated delivery date unset for other states`(trackingCode: String) {
        val tracker = create(trackingCode, ShipmentCarrier.XPO)

        assertThat(tracker?.estimatedDeliveryDate).isNull()
    }

    @Test
    fun `createForTrackingCode sets the initial delivery attempt to the delivered event`() {
        val tracker = create("PRO-DELIVERED-1", ShipmentCarrier.XPO)!!

        assertThat(tracker.carrierDetail?.initialDeliveryAttempt).isEqualTo(tracker.trackingDetails.last().updatedAt)
    }

    @Test
    fun `createForTrackingCode sets the initial delivery attempt to the out for delivery event on return`() {
        val tracker = create("PRO-RETURN_TO_SENDER-1", ShipmentCarrier.XPO)!!

        val outForDelivery = tracker.trackingDetails.single { it.status == TrackingStatus.OUT_FOR_DELIVERY }
        assertThat(tracker.carrierDetail?.initialDeliveryAttempt).isEqualTo(outForDelivery.updatedAt)
    }

    @ParameterizedTest
    @ValueSource(strings = ["PRO-IN_TRANSIT-1", "PRO-FAILURE-1", "PRO-CANCELLED-1"])
    fun `createForTrackingCode leaves the initial delivery attempt unset without a delivery attempt`(code: String) {
        val tracker = create(code, ShipmentCarrier.XPO)

        assertThat(tracker?.carrierDetail?.initialDeliveryAttempt).isNull()
    }

    @Test
    fun `createForTrackingCode uses an unknown carrier and no source when none is given`() {
        val tracker = create(IN_TRANSIT_PALLET_PRO, carrier = null)!!

        assertThat(tracker.carrier).isEqualTo(ShipmentTrackingCarrier.SHIPMENT_TRACKING_CARRIER_UNKNOWN)
        assertThat(tracker.trackingDetails.map { it.trackingSource }).containsOnlyNulls()
    }

    @Test
    fun `createForTrackingCode returns null without a status keyword`() {
        assertThat(create("PRO12345600k", ShipmentCarrier.AAA_COOPER)).isNull()
    }

    @ParameterizedTest
    @ValueSource(strings = [Env.PRODUCTION, Env.TOOLS, Env.TOOLS2, Env.DEVELOPMENT, Env.SANDBOX, Env.TEST])
    fun `createForTrackingCode returns null outside staging and prerelease`(envName: String) {
        assertThat(create(IN_TRANSIT_PALLET_PRO, ShipmentCarrier.AAA_COOPER, envName = envName)).isNull()
    }

    @Test
    fun `createForTrackingCode gives the same shipment and tracking code the same tracker id`() {
        val first = create(IN_TRANSIT_PALLET_PRO, ShipmentCarrier.AAA_COOPER)
        val second = create(IN_TRANSIT_PALLET_PRO, ShipmentCarrier.AAA_COOPER)

        assertThat(first?.vendorTrackerId).isEqualTo(second?.vendorTrackerId)
    }

    @Test
    fun `createForTrackingCode gives shipments sharing a tracking code different tracker ids`() {
        val first = create(IN_TRANSIT_PALLET_PRO, ShipmentCarrier.AAA_COOPER)
        val second = create(IN_TRANSIT_PALLET_PRO, ShipmentCarrier.AAA_COOPER, shipmentToken = OTHER_SHIPMENT_TOKEN)

        assertThat(first?.vendorTrackerId).isNotEqualTo(second?.vendorTrackerId)
        assertThat(second?.vendorTrackerId).hasSize(MAX_EASY_POST_TRACKER_ID_LENGTH)
    }

    @Test
    fun `rebuildFromStoredTracker keeps the tracking code and anchors events to when the tracker was stored`() {
        val createdAt = DateTime(2026, 11, 10, 8, 30, DateTimeZone.UTC)
        val storedTrackerId = create("PRO-FAILURE-1", ShipmentCarrier.SAIA)!!.vendorTrackerId!!

        val tracker = factory(Env.STAGING2).rebuildFromStoredTracker(
            vendorTrackerId = storedTrackerId,
            trackingCode = "PRO-FAILURE-1",
            carrier = ShipmentTrackingCarrier.SAIA,
            createdAt = createdAt,
        )!!

        assertThat(tracker.trackingCode).isEqualTo("PRO-FAILURE-1")
        assertThat(tracker.status).isEqualTo(TrackingStatus.FAILURE)
        assertThat(tracker.carrier).isEqualTo(ShipmentTrackingCarrier.SAIA)
        assertThat(tracker.trackingDetails.last().updatedAt).isEqualTo("2026-11-10T08:30:00Z")
        assertThat(tracker.vendorTrackerId).isEqualTo(storedTrackerId)
    }

    @Test
    fun `rebuildFromStoredTracker returns null for a real EasyPost tracker id`() {
        assertThat(
            factory(Env.STAGING2).rebuildFromStoredTracker(
                vendorTrackerId = "trk_50a8cfc37446450c9e2148d240ee8ede",
                trackingCode = IN_TRANSIT_PALLET_PRO,
                carrier = ShipmentTrackingCarrier.AAA_COOPER,
                createdAt = now,
            ),
        ).isNull()
    }

    @Test
    fun `rebuildFromStoredTracker returns null in production`() {
        assertThat(
            factory(Env.PRODUCTION).rebuildFromStoredTracker(
                vendorTrackerId = "trk_fake_03_0123456789abcdef01234567",
                trackingCode = IN_TRANSIT_PALLET_PRO,
                carrier = ShipmentTrackingCarrier.AAA_COOPER,
                createdAt = now,
            ),
        ).isNull()
    }

    @Test
    fun `isFakeTrackerId recognises fake tracker ids on staging only`() {
        val fakeTrackerId = create(IN_TRANSIT_PALLET_PRO, ShipmentCarrier.AAA_COOPER)!!.vendorTrackerId!!

        assertThat(factory(Env.STAGING2).isFakeTrackerId(fakeTrackerId)).isTrue()
        assertThat(factory(Env.STAGING2).isFakeTrackerId("trk_50a8cfc37446450c9e2148d240ee8ede")).isFalse()
        assertThat(factory(Env.PRODUCTION).isFakeTrackerId(fakeTrackerId)).isFalse()
    }

    private fun create(
        trackingCode: String,
        carrier: ShipmentCarrier?,
        envName: String = Env.STAGING2,
        shipmentToken: String = SHIPMENT_TOKEN,
    ): ShipmentTracker? {
        return factory(envName).createForTrackingCode(trackingCode, carrier, shipmentToken)
    }

    private fun factory(envName: String): StagingFakeTrackerFactory {
        return StagingFakeTrackerFactory(
            env = RealEnv(name = envName, infrastructureName = envName),
            clock = clock,
        )
    }
}
