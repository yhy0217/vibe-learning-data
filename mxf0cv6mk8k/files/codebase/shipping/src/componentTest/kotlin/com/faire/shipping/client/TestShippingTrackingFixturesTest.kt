package com.faire.shipping.client

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Shipment
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class TestShippingTrackingFixturesTest {
    @Test
    fun `trackingStatusFor returns fake tracker statuses`() {
        assertThat(
            TestShippingTrackingFixtures.trackingStatusFor(TestShippingTrackingFixtures.FAKE_TRACKING_CODE_UNKNOWN),
        ).isEqualTo(Shipment.TrackingStatus.UNKNOWN)
        assertThat(
            TestShippingTrackingFixtures.trackingStatusFor(TestShippingTrackingFixtures.FAKE_TRACKING_CODE_PRE_TRANSIT),
        ).isEqualTo(Shipment.TrackingStatus.PRE_TRANSIT)
        assertThat(
            TestShippingTrackingFixtures.trackingStatusFor(TestShippingTrackingFixtures.FAKE_TRACKING_CODE_ERROR),
        ).isEqualTo(Shipment.TrackingStatus.ERROR)
        assertThat(
            TestShippingTrackingFixtures.trackingStatusFor(TestShippingTrackingFixtures.FAKE_TRACKING_CODE_RETURN),
        ).isEqualTo(Shipment.TrackingStatus.RETURN_TO_SENDER)
        assertThat(
            TestShippingTrackingFixtures.trackingStatusFor(TestShippingTrackingFixtures.FAKE_TRACKING_CODE_FAILURE),
        ).isEqualTo(Shipment.TrackingStatus.FAILURE)
        assertThat(
            TestShippingTrackingFixtures.trackingStatusFor(TestShippingTrackingFixtures.FAKE_TRACKING_CODE_DELIVERED),
        ).isEqualTo(Shipment.TrackingStatus.DELIVERED)
        assertThat(
            TestShippingTrackingFixtures.trackingStatusFor(TestShippingTrackingFixtures.FAKE_TRACKING_CODE_IN_TRANSIT),
        ).isEqualTo(Shipment.TrackingStatus.IN_TRANSIT)
    }

    @Test
    fun `trackedStatusesFor returns fake tracker history`() {
        assertThat(
            TestShippingTrackingFixtures.trackedStatusesFor(TestShippingTrackingFixtures.FAKE_TRACKING_CODE_DELIVERED),
        ).containsExactly(
            Shipment.TrackingStatus.UNKNOWN,
            Shipment.TrackingStatus.PRE_TRANSIT,
            Shipment.TrackingStatus.IN_TRANSIT,
            Shipment.TrackingStatus.OUT_FOR_DELIVERY,
            Shipment.TrackingStatus.DELIVERED,
        )
    }

    @Test
    fun `testTrackingCodes returns staging test codes`() {
        assertThat(
            TestShippingTrackingFixtures.testTrackingCodes(
                listOf(
                    TestShippingTrackingFixtures.FAKE_TRACKING_CODE_PRE_TRANSIT,
                    "EZ2000000002",
                    TestShippingTrackingFixtures.FAKE_TRACKING_CODE_IN_TRANSIT,
                ),
            ),
        ).containsExactly(
            TestShippingTrackingFixtures.FAKE_TRACKING_CODE_PRE_TRANSIT,
            "EZ2000000002",
        )
    }

    @Test
    fun `default URLs are generic shipping test URLs`() {
        assertThat(TestShippingTrackingFixtures.DEFAULT_TRACKING_URL).isEqualTo("https://tracking.test/")
        assertThat(TestShippingTrackingFixtures.FAKE_SHIPPING_LABEL_URL).isEqualTo("https://shipping.test/labels/sample.pdf")
    }
}
