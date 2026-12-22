package com.faire.shipping.trackers.actions

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.shipments.factory.FakeShipmentTrackingServiceFactory
import com.faire.shipments.factory.ShipmentTrackingServiceFactory
import com.faire.shipping.proto.TestingTrackingCodesRpcRequest
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.SHIPPING)
internal class IsTestTrackingCodesRPCActionIsTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            bind<ShipmentTrackingServiceFactory>().to<FakeShipmentTrackingServiceFactory>()
        }
    }

    @Inject
    private lateinit var isTestTrackingCodesRPCAction: IsTestTrackingCodesRPCAction

    @Test
    fun `isTestingTrackingCode returns list of test tracking codes`() {
        val getTrackerRequest = TestingTrackingCodesRpcRequest(
            trackingCodes = listOf("EZ1000000001", "NotTest_123456"),
            shipmentCarrier = ShipmentTrackingCarrier.UPS,
        )

        val response = isTestTrackingCodesRPCAction.TestingTrackingCodes(getTrackerRequest)
        assertThat(response.testTrackingCodes).containsExactly("EZ1000000001")
        assertThat(response.testTrackingCodes).doesNotContain("NotTest_123456")
    }

    @Test
    fun `isTestingTrackingCode returns empty list if no test tracking codes`() {
        val getTrackerRequest = TestingTrackingCodesRpcRequest(
            trackingCodes = listOf("NotTest_123456"),
            shipmentCarrier = ShipmentTrackingCarrier.UPS,
        )

        val response = isTestTrackingCodesRPCAction.TestingTrackingCodes(getTrackerRequest)
        assertThat(response.testTrackingCodes).doesNotContain("NotTest_123456")
        assertThat(response.testTrackingCodes).isEmpty()
    }
}
