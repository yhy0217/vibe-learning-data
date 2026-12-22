package com.faire.shipping.trackers.actions

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Shipment.TrackingStatus.IN_TRANSIT
import com.faire.proto.shipping.api.ShipmentTracker
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.shipments.ShipmentCarrier
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.proto.GetOrCreateShipmentTrackerRpcRequest
import com.faire.shipping.proto.GetOrCreateShipmentTrackerRpcRequest.ShipmentTrackingData
import com.faire.vendor.easypost.FakeEasyPostServiceApi
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class GetOrCreateShipmentTrackerRPCActionTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestShippingAppModule(),
    )

    @Inject
    private lateinit var getOrCreateShipmentTrackerRPCAction: GetOrCreateShipmentTrackerRPCAction

    @Inject
    private lateinit var easyPostServiceApi: FakeEasyPostServiceApi

    @Test
    fun `createTracker returns the correct shipment tracking information`() {
        val createTrackerResponse = getOrCreateShipmentTrackerRPCAction.GetOrCreateTracker(
            GetOrCreateShipmentTrackerRpcRequest(
                shipmentTrackingData = ShipmentTrackingData(
                    carrier = ShipmentCarrier.UPS.easyPostName,
                    trackingCode = "123456",
                ),
                shipmentCarrier = ShipmentTrackingCarrier.UPS,
            ),

        )

        with(createTrackerResponse.tracker!!) {
            assertThat(this.carrier).isEqualTo(ShipmentTrackingCarrier.UPS)
            assertThat(this.status).isEqualTo(IN_TRANSIT)
            assertThat(this.trackingCode).isEqualTo("123456")
            assertThat(this.vendor).isEqualTo(ShipmentTracker.ShipmentTrackingVendor.EASY_POST)
        }
    }

    @Test
    fun `createTracker returns null when a tracker was not created successfully`() {
        easyPostServiceApi.failNextCreateTrackerRequest(message = "Invalid input")
        val createTrackerResponse = getOrCreateShipmentTrackerRPCAction.GetOrCreateTracker(
            GetOrCreateShipmentTrackerRpcRequest(
                shipmentTrackingData = ShipmentTrackingData(
                    carrier = ShipmentCarrier.UPS.easyPostName,
                    trackingCode = "123456",
                ),
                shipmentCarrier = ShipmentTrackingCarrier.UPS,
            ),

        )

        assertThat(createTrackerResponse.tracker).isNull()
    }
}
