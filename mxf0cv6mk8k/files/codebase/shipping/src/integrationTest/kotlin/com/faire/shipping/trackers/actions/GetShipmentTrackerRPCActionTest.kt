package com.faire.shipping.trackers.actions

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Shipment.TrackingStatus
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor
import com.faire.shipments.ShipmentCarrier
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.proto.GetShipmentTrackerRpcRequest
import com.faire.vendor.easypost.FakeEasyPostServiceApi
import com.faire.vendor.easypost.api.EasyPostShipmentTrackingApi
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class GetShipmentTrackerRPCActionTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestShippingAppModule(),
    )

    @Inject
    private lateinit var getShipmentTrackerRPCAction: GetShipmentTrackerRPCAction

    @Inject
    private lateinit var easyPostServiceApi: FakeEasyPostServiceApi

    @Inject
    private lateinit var easyPostShipmentTrackingApi: EasyPostShipmentTrackingApi

    @Test
    fun `GetShipmentTracker returns successfully`() {
        // Create tracker first using EasyPostShipmentTrackingApi directly
        val createdTracker = easyPostShipmentTrackingApi.createTracker(
            trackingCode = "123456",
            carrier = ShipmentCarrier.UPS,
        )
        // Get tracker by ID
        val getTrackerRequest = GetShipmentTrackerRpcRequest(
            vendorTrackerId = createdTracker?.vendorTrackerId,
        )

        val response = getShipmentTrackerRPCAction.GetTrackerByTrackingId(getTrackerRequest)
        with(response.tracker!!) {
            assertThat(this.carrier).isEqualTo(ShipmentTrackingCarrier.UPS)
            assertThat(this.status).isEqualTo(TrackingStatus.IN_TRANSIT)
            assertThat(this.trackingCode).isEqualTo(trackingCode)
            assertThat(this.vendor).isEqualTo(ShipmentTrackingVendor.EASY_POST)
            assertThat(this.vendorTrackerId).isEqualTo(vendorTrackerId)
        }
    }

    @Test
    fun `GetTrackerById returns null when a tracker does not exist with the given tracking number`() {
        easyPostServiceApi.failNextGetTrackerRequest(message = "Tracker does not exist")
        val getTrackerRequest = GetShipmentTrackerRpcRequest(
            vendorTrackerId = "test_123456",
        )
        val response = getShipmentTrackerRPCAction.GetTrackerByTrackingId(getTrackerRequest)
        assertThat(response.tracker).isNull()
    }
}
