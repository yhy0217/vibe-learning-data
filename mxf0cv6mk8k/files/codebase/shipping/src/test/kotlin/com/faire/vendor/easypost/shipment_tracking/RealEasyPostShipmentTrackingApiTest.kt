package com.faire.vendor.easypost.shipment_tracking

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Shipment.TrackingStatus
import com.faire.proto.easypost.EasyPostTracker
import com.faire.proto.easypost.EasyPostUserType
import com.faire.proto.shipping.api.ShipmentTracker
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor
import com.faire.retrofit.FakeCall
import com.faire.retrofit.FakeFailedCall
import com.faire.shipments.ShipmentCarrier
import com.faire.vendor.easypost.api.EasyPostServiceApi
import com.faire.vendor.easypost.api.TrackerCreationResult
import com.faire.vendor.easypost.service.EasyPostServiceApiSelector
import com.faire.vendor.easypost.shipment_tracking.RealEasyPostShipmentTrackingApi.Companion.UNKNOWN_ERROR_CODE
import com.faire.vendor.easypost.shipment_tracking.RealEasyPostShipmentTrackingApi.Companion.UNSUPPORTED_CARRIER_CODE
import com.google.gson.Gson
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import retrofit2.Response

private const val TRACKING_CODE = "TRACK123"
private const val TRACKER_ID = "trk_123"

@TagProductArea(ProductArea.SHIPPING)
internal class RealEasyPostShipmentTrackingApiTest {
    private val mockParentEasyPostServiceApi: EasyPostServiceApi = mockk()
    private val mockChildEasyPostServiceApi: EasyPostServiceApi = mockk()
    private val mockEasyPostServiceApiSelector: EasyPostServiceApiSelector = mockk {
        every { getForUserType(EasyPostUserType.PARENT_USER) } returns mockParentEasyPostServiceApi
        every { getForUserType(EasyPostUserType.CHILD_USER) } returns mockChildEasyPostServiceApi
    }
    private val gson = Gson()
    private lateinit var api: RealEasyPostShipmentTrackingApi

    @BeforeEach
    fun setUp() {
        api = RealEasyPostShipmentTrackingApi(
            easyPostServiceApiSelector = mockEasyPostServiceApiSelector,
            easyPostServiceApi = mockParentEasyPostServiceApi,
            gson = gson,
        )
    }

    @Test
    fun `getTracker returns shipment tracking information for the matching tracking code`() {
        val tracker = easyPostTracker()
        val otherTracker = tracker.copy(id = "trk_other", tracking_code = "OTHER123")
        every { mockParentEasyPostServiceApi.getTrackers(TRACKING_CODE) } returns
            FakeCall.mock { Response.success(listOf(otherTracker, tracker)) }

        assertUpsTracker(api.getTracker(TRACKING_CODE)!!)
    }

    @Test
    fun `getTracker returns null when no trackers are returned`() {
        every { mockParentEasyPostServiceApi.getTrackers(TRACKING_CODE) } returns
            FakeCall.mock { Response.success(listOf()) }

        assertThat(api.getTracker(TRACKING_CODE)).isNull()
    }

    @Test
    fun `getTracker returns null on an HTTP error`() {
        every { mockParentEasyPostServiceApi.getTrackers(TRACKING_CODE) } returns
            FakeFailedCall(code = 400, errorBody = """{"error":{"message":"Invalid tracking code"}}""")

        assertThat(api.getTracker(TRACKING_CODE)).isNull()
    }

    @Test
    fun `getTrackerById returns the correct shipment tracking information`() {
        every { mockParentEasyPostServiceApi.getTracker(TRACKER_ID) } returns
            FakeCall.mock { Response.success(easyPostTracker()) }

        assertUpsTracker(api.getTrackerById(ShipmentTrackingCarrier.UPS, TRACKER_ID)!!)
    }

    @Test
    fun `getTrackerById returns null when no tracker is returned`() {
        every { mockParentEasyPostServiceApi.getTracker(TRACKER_ID) } returns
            FakeCall.mock { Response.success(null) }

        assertThat(api.getTrackerById(ShipmentTrackingCarrier.UPS, TRACKER_ID)).isNull()
    }

    @Test
    fun `getTrackerById returns null on an HTTP error`() {
        every { mockParentEasyPostServiceApi.getTracker(TRACKER_ID) } returns
            FakeFailedCall(code = 404, errorBody = """{"error":{"message":"Tracker not found"}}""")

        assertThat(api.getTrackerById(ShipmentTrackingCarrier.UPS, TRACKER_ID)).isNull()
    }

    @Test
    fun `createTracker returns the correct shipment tracking information`() {
        every { mockParentEasyPostServiceApi.createTracker(TRACKING_CODE, ShipmentCarrier.UPS.easyPostName) } returns
            FakeCall.mock { Response.success(easyPostTracker()) }

        assertUpsTracker(api.createTracker(trackingCode = TRACKING_CODE, carrier = ShipmentCarrier.UPS)!!)
    }

    @Test
    fun `non USPS DHL eCommerce tracking codes are still sent to DHL`() {
        val carrier = ShipmentCarrier.DHL_ECOMMERCE
        val trackingCode = "RR123456789DE"
        every { mockParentEasyPostServiceApi.createTracker(trackingCode, carrier.easyPostName) } returns
            FakeCall.mock {
                Response.success(easyPostTracker().copy(tracking_code = trackingCode, carrier = carrier.easyPostName))
            }

        assertThat(api.createTracker(trackingCode = trackingCode, carrier = carrier)!!.carrier)
            .isEqualTo(ShipmentTrackingCarrier.DHL_ECOMMERCE)
    }

    @Test
    fun `createTracker returns null when no tracker is created`() {
        every { mockParentEasyPostServiceApi.createTracker(TRACKING_CODE, ShipmentCarrier.UPS.easyPostName) } returns
            FakeCall.mock { Response.success(null) }

        assertThat(api.createTracker(trackingCode = TRACKING_CODE, carrier = ShipmentCarrier.UPS)).isNull()
    }

    @Test
    fun `createTracker returns null on an HTTP error`() {
        every { mockParentEasyPostServiceApi.createTracker(TRACKING_CODE, ShipmentCarrier.UPS.easyPostName) } returns
            FakeFailedCall(code = 400, errorBody = """{"error":{"message":"Invalid input"}}""")

        assertThat(api.createTracker(trackingCode = TRACKING_CODE, carrier = ShipmentCarrier.UPS)).isNull()
    }

    @Test
    fun `massageErrorCode rewrites INVALID_PARAMS to UNSUPPORTED_CARRIER when message matches`() {
        val result = RealEasyPostShipmentTrackingApi.massageErrorCode(
            code = "TRACKER.INVALID_PARAMS",
            message = "The carrier you have provided is not supported by EasyPost.",
        )
        assertThat(result).isEqualTo(UNSUPPORTED_CARRIER_CODE)
    }

    @Test
    fun `massageErrorCode preserves INVALID_PARAMS when message does not match`() {
        val result = RealEasyPostShipmentTrackingApi.massageErrorCode(
            code = "TRACKER.INVALID_PARAMS",
            message = "The tracking code is not valid.",
        )
        assertThat(result).isEqualTo("TRACKER.INVALID_PARAMS")
    }

    @Test
    fun `massageErrorCode preserves INVALID_PARAMS when message is null`() {
        val result = RealEasyPostShipmentTrackingApi.massageErrorCode(code = "TRACKER.INVALID_PARAMS", message = null)
        assertThat(result).isEqualTo("TRACKER.INVALID_PARAMS")
    }

    @Test
    fun `massageErrorCode passes through CARRIER_CODE_MISMATCH unchanged`() {
        val result = RealEasyPostShipmentTrackingApi.massageErrorCode(
            code = "TRACKER.CARRIER_CODE_MISMATCH",
            message = "The tracking number does not belong to the carrier you specified.",
        )
        assertThat(result).isEqualTo("TRACKER.CARRIER_CODE_MISMATCH")
    }

    @Test
    fun `massageErrorCode passes through other error codes unchanged`() {
        val result = RealEasyPostShipmentTrackingApi.massageErrorCode(code = "TRACKER.NOT_FOUND", message = "Tracker not found")
        assertThat(result).isEqualTo("TRACKER.NOT_FOUND")
    }

    @Test
    fun `DHL eCommerce barcode validation uses USPS and retains DHL for validity reuse`() {
        val trackingCode = "9212345678901234567891"
        val uspsName = ShipmentCarrier.USPS.easyPostName
        every { mockParentEasyPostServiceApi.createTracker(trackingCode, uspsName) } returns
            FakeCall.mock {
                Response.success(easyPostTracker().copy(tracking_code = trackingCode, carrier = uspsName))
            }

        val result = api.createTrackerForValidation(
            trackingCode = trackingCode,
            carrier = ShipmentCarrier.DHL_ECOMMERCE,
            brandProvidedCarrier = null,
        ) as TrackerCreationResult.Success

        assertThat(result.tracker.carrier).isEqualTo(ShipmentTrackingCarrier.DHL_ECOMMERCE)
    }

    @Test
    fun `createTrackerForValidation returns Success with tracker when API call succeeds`() {
        val tracker = EasyPostTracker(
            id = "trk_123",
            tracking_code = "TRACK123",
            status = EasyPostTracker.Status.in_transit,
            carrier = "ups",
        )
        every { mockParentEasyPostServiceApi.createTracker(any(), any()) } returns
            FakeCall.mock { Response.success(tracker) }

        val result = api.createTrackerForValidation(
            trackingCode = "TRACK123",
            carrier = null,
            brandProvidedCarrier = "UPS",
        )

        assertThat(result).isInstanceOf(TrackerCreationResult.Success::class.java)
        val successResult = result as TrackerCreationResult.Success
        assertThat(successResult.tracker.trackingCode).isEqualTo("TRACK123")
    }

    @Test
    fun `createTrackerForValidation returns UNKNOWN_ERROR when error response has unexpected format`() {
        every { mockParentEasyPostServiceApi.createTracker(any(), any()) } returns
            FakeFailedCall<EasyPostTracker?>(
                errorBody = """{"unexpected_field": "some value"}""",
            )

        val result = api.createTrackerForValidation(
            trackingCode = "TRACK123",
            carrier = null,
            brandProvidedCarrier = "SomeCarrier",
        )

        assertThat(result).isInstanceOf(TrackerCreationResult.Failure::class.java)
        assertThat((result as TrackerCreationResult.Failure).errorCode).isEqualTo(UNKNOWN_ERROR_CODE)
    }

    @Test
    fun `createTrackerForValidation returns UNKNOWN_ERROR when error response is not valid JSON`() {
        every { mockParentEasyPostServiceApi.createTracker(any(), any()) } returns
            FakeFailedCall<EasyPostTracker?>(
                errorBody = "not valid json",
            )

        val result = api.createTrackerForValidation(
            trackingCode = "TRACK123",
            carrier = null,
            brandProvidedCarrier = "SomeCarrier",
        )

        assertThat(result).isInstanceOf(TrackerCreationResult.Failure::class.java)
        assertThat((result as TrackerCreationResult.Failure).errorCode).isEqualTo(UNKNOWN_ERROR_CODE)
    }

    @Test
    fun `createTrackerForValidation returns UNKNOWN_ERROR when error response has null code`() {
        every { mockParentEasyPostServiceApi.createTracker(any(), any()) } returns
            FakeFailedCall<EasyPostTracker?>(
                errorBody = """{"error": {"code": null, "message": "some error"}}""",
            )

        val result = api.createTrackerForValidation(
            trackingCode = "TRACK123",
            carrier = null,
            brandProvidedCarrier = "SomeCarrier",
        )

        assertThat(result).isInstanceOf(TrackerCreationResult.Failure::class.java)
        assertThat((result as TrackerCreationResult.Failure).errorCode).isEqualTo(UNKNOWN_ERROR_CODE)
    }

    @Test
    fun `getTrackerById uses the child user when carrier is UPS_DAP`() {
        val tracker = easyPostTracker()
        every { mockChildEasyPostServiceApi.getTracker("trk_123") } returns
            FakeCall.mock { Response.success(tracker) }

        api.getTrackerById(carrier = ShipmentTrackingCarrier.UPS_DAP, vendorTrackerId = "trk_123")

        verify(exactly = 1) { mockEasyPostServiceApiSelector.getForUserType(EasyPostUserType.CHILD_USER) }
        verify(exactly = 0) { mockEasyPostServiceApiSelector.getForUserType(EasyPostUserType.PARENT_USER) }
    }

    @Test
    fun `getTrackerById uses the parent user when carrier is UPS`() {
        val tracker = easyPostTracker()
        every { mockParentEasyPostServiceApi.getTracker("trk_123") } returns
            FakeCall.mock { Response.success(tracker) }

        api.getTrackerById(carrier = ShipmentTrackingCarrier.UPS, vendorTrackerId = "trk_123")

        verify(exactly = 1) { mockEasyPostServiceApiSelector.getForUserType(EasyPostUserType.PARENT_USER) }
        verify(exactly = 0) { mockEasyPostServiceApiSelector.getForUserType(EasyPostUserType.CHILD_USER) }
    }

    @Test
    fun `getTrackerById uses the parent user when carrier is null`() {
        val tracker = easyPostTracker()
        every { mockParentEasyPostServiceApi.getTracker("trk_123") } returns
            FakeCall.mock { Response.success(tracker) }

        api.getTrackerById(carrier = null, vendorTrackerId = "trk_123")

        verify(exactly = 1) { mockEasyPostServiceApiSelector.getForUserType(EasyPostUserType.PARENT_USER) }
        verify(exactly = 0) { mockEasyPostServiceApiSelector.getForUserType(EasyPostUserType.CHILD_USER) }
    }

    @Test
    fun `createTracker uses the child user when carrier is UPS_DAP`() {
        val tracker = easyPostTracker()
        every { mockChildEasyPostServiceApi.createTracker(any(), any()) } returns
            FakeCall.mock { Response.success(tracker) }

        api.createTracker(trackingCode = "TRACK123", carrier = ShipmentCarrier.UPS_DAP)

        verify(exactly = 1) { mockEasyPostServiceApiSelector.getForUserType(EasyPostUserType.CHILD_USER) }
        verify(exactly = 0) { mockEasyPostServiceApiSelector.getForUserType(EasyPostUserType.PARENT_USER) }
    }

    @Test
    fun `createTracker uses the parent user when carrier is UPS`() {
        val tracker = easyPostTracker()
        every { mockParentEasyPostServiceApi.createTracker(any(), any()) } returns
            FakeCall.mock { Response.success(tracker) }

        api.createTracker(trackingCode = "TRACK123", carrier = ShipmentCarrier.UPS)

        verify(exactly = 1) { mockEasyPostServiceApiSelector.getForUserType(EasyPostUserType.PARENT_USER) }
        verify(exactly = 0) { mockEasyPostServiceApiSelector.getForUserType(EasyPostUserType.CHILD_USER) }
    }

    @Test
    fun `createTrackerForValidation uses the child user when carrier is UPS_DAP`() {
        val tracker = easyPostTracker()
        every { mockChildEasyPostServiceApi.createTracker(any(), any()) } returns
            FakeCall.mock { Response.success(tracker) }

        api.createTrackerForValidation(
            trackingCode = "TRACK123",
            carrier = ShipmentCarrier.UPS_DAP,
            brandProvidedCarrier = null,
        )

        verify(exactly = 1) { mockEasyPostServiceApiSelector.getForUserType(EasyPostUserType.CHILD_USER) }
        verify(exactly = 0) { mockEasyPostServiceApiSelector.getForUserType(EasyPostUserType.PARENT_USER) }
    }

    @Test
    fun `createTrackerForValidation uses the parent user when carrier is UPS`() {
        val tracker = easyPostTracker()
        every { mockParentEasyPostServiceApi.createTracker(any(), any()) } returns
            FakeCall.mock { Response.success(tracker) }

        api.createTrackerForValidation(
            trackingCode = "TRACK123",
            carrier = ShipmentCarrier.UPS,
            brandProvidedCarrier = null,
        )

        verify(exactly = 1) { mockEasyPostServiceApiSelector.getForUserType(EasyPostUserType.PARENT_USER) }
        verify(exactly = 0) { mockEasyPostServiceApiSelector.getForUserType(EasyPostUserType.CHILD_USER) }
    }

    private fun assertUpsTracker(tracker: ShipmentTracker) {
        with(tracker) {
            assertThat(carrier).isEqualTo(ShipmentTrackingCarrier.UPS)
            assertThat(status).isEqualTo(TrackingStatus.IN_TRANSIT)
            assertThat(trackingCode).isEqualTo(TRACKING_CODE)
            assertThat(vendor).isEqualTo(ShipmentTrackingVendor.EASY_POST)
            assertThat(vendorTrackerId).isEqualTo(TRACKER_ID)
        }
    }

    private fun easyPostTracker(): EasyPostTracker = EasyPostTracker(
        id = TRACKER_ID,
        tracking_code = TRACKING_CODE,
        status = EasyPostTracker.Status.in_transit,
        carrier = "ups",
    )
}
