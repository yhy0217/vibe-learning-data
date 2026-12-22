package com.faire.vendor.sapient

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier.ROYAL_MAIL
import com.faire.vendor.sapient.api.FakeSapientServiceApi
import com.faire.vendor.sapient.api.RealSapientClient
import com.google.gson.Gson
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val FAKE_ROYALMAIL_TRACKING_CODE = "test123456"

@TagProductArea(ProductArea.SAPIENT)
internal class RealSapientClientTest {
    private val sapientServiceApi = FakeSapientServiceApi()
    private val sapientClient = RealSapientClient(sapientServiceApi, Gson())

    @Test
    fun `createTracker returns the correct shipment tracking information`() {
        with(sapientClient.createTracker(FAKE_ROYALMAIL_TRACKING_CODE)!!) {
            assertThat(trackingCode).isEqualTo(FAKE_ROYALMAIL_TRACKING_CODE)
            assertThat(carrier).isEqualTo(ROYAL_MAIL)
            assertThat(vendorShipmentId).isNotNull()
        }
    }

    @Test
    fun `createTracker returns null when a tracker was not created successfully`() {
        sapientServiceApi.failNextCreateTrackerRequestWith(listOf())

        val shipmentTracker = sapientClient.createTracker(FAKE_ROYALMAIL_TRACKING_CODE)
        assertThat(shipmentTracker).isNull()
    }
}
