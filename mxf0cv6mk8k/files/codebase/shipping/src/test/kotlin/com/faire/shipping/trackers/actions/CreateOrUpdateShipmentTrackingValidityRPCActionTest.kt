package com.faire.shipping.trackers.actions

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ShipmentTrackingValidity
import com.faire.proto.shipping.api.ShipmentTracker
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.shipments.ShipmentCarrier
import com.faire.vendor.easypost.api.TrackerCreationResult
import com.faire.vendor.easypost.shipment_tracking.RealEasyPostShipmentTrackingApi.Companion.UNKNOWN_ERROR_CODE
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class CreateOrUpdateShipmentTrackingValidityRPCActionTest {
    @Test
    fun `mapResult - success result maps to VALID with tracker carrier`() {
        val tracker = ShipmentTracker(carrier = ShipmentTrackingCarrier.FEDEX)
        val result = CreateOrUpdateShipmentTrackingValidityRPCAction.mapResult(
            result = TrackerCreationResult.Success(tracker = tracker),
            carrier = ShipmentCarrier.UPS,
        )
        assertThat(result.first).isEqualTo(ShipmentTrackingValidity.VALID)
        assertThat(result.second).isNull()
        assertThat(result.third).isEqualTo(ShipmentTrackingCarrier.FEDEX)
    }

    @Test
    fun `mapResult - success result falls back to resolved carrier when tracker has no carrier`() {
        val tracker = ShipmentTracker(carrier = null)
        val result = CreateOrUpdateShipmentTrackingValidityRPCAction.mapResult(
            result = TrackerCreationResult.Success(tracker = tracker),
            carrier = ShipmentCarrier.UPS,
        )
        assertThat(result.first).isEqualTo(ShipmentTrackingValidity.VALID)
        assertThat(result.third).isEqualTo(ShipmentTrackingCarrier.UPS)
    }

    @Test
    fun `mapResult - success result uses UNKNOWN carrier when neither tracker nor resolved carrier available`() {
        val tracker = ShipmentTracker(carrier = null)
        val result = CreateOrUpdateShipmentTrackingValidityRPCAction.mapResult(
            result = TrackerCreationResult.Success(tracker = tracker),
            carrier = null,
        )
        assertThat(result.third).isEqualTo(ShipmentTrackingCarrier.SHIPMENT_TRACKING_CARRIER_UNKNOWN)
    }

    @Test
    fun `mapResult - UNSUPPORTED_CARRIER maps to UNRECOGNIZED_CARRIER`() {
        val result = CreateOrUpdateShipmentTrackingValidityRPCAction.mapResult(
            result = TrackerCreationResult.Failure(errorCode = "TRACKER.UNSUPPORTED_CARRIER"),
            carrier = null,
        )
        assertThat(result.first).isEqualTo(ShipmentTrackingValidity.UNRECOGNIZED_CARRIER)
        assertThat(result.second).isEqualTo("TRACKER.UNSUPPORTED_CARRIER")
    }

    @Test
    fun `mapResult - CARRIER_CODE_MISMATCH maps to INVALID_TRACKING_CODE`() {
        val result = CreateOrUpdateShipmentTrackingValidityRPCAction.mapResult(
            result = TrackerCreationResult.Failure(errorCode = "TRACKER.CARRIER_CODE_MISMATCH"),
            carrier = null,
        )
        assertThat(result.first).isEqualTo(ShipmentTrackingValidity.INVALID_TRACKING_CODE)
        assertThat(result.second).isEqualTo("TRACKER.CARRIER_CODE_MISMATCH")
    }

    @Test
    fun `mapResult - UNKNOWN_ERROR maps to TRANSIENT_ERROR`() {
        val result = CreateOrUpdateShipmentTrackingValidityRPCAction.mapResult(
            result = TrackerCreationResult.Failure(errorCode = UNKNOWN_ERROR_CODE),
            carrier = null,
        )
        assertThat(result.first).isEqualTo(ShipmentTrackingValidity.TRANSIENT_ERROR)
        assertThat(result.second).isEqualTo(UNKNOWN_ERROR_CODE)
    }

    @Test
    fun `mapResult - other error codes map to OTHER_ERROR`() {
        val result = CreateOrUpdateShipmentTrackingValidityRPCAction.mapResult(
            result = TrackerCreationResult.Failure(errorCode = "TRACKER.INVALID_PARAMS"),
            carrier = null,
        )
        assertThat(result.first).isEqualTo(ShipmentTrackingValidity.OTHER_ERROR)
        assertThat(result.second).isEqualTo("TRACKER.INVALID_PARAMS")
    }

    @Test
    fun `mapResult - failure result uses resolved carrier for tracking carrier`() {
        val result = CreateOrUpdateShipmentTrackingValidityRPCAction.mapResult(
            result = TrackerCreationResult.Failure(errorCode = "TRACKER.NOT_FOUND"),
            carrier = ShipmentCarrier.FEDEX,
        )
        assertThat(result.third).isEqualTo(ShipmentTrackingCarrier.FEDEX)
    }

    @Test
    fun `mapResult - failure result uses UNKNOWN carrier when no resolved carrier`() {
        val result = CreateOrUpdateShipmentTrackingValidityRPCAction.mapResult(
            result = TrackerCreationResult.Failure(errorCode = "TRACKER.NOT_FOUND"),
            carrier = null,
        )
        assertThat(result.third).isEqualTo(ShipmentTrackingCarrier.SHIPMENT_TRACKING_CARRIER_UNKNOWN)
    }
}
