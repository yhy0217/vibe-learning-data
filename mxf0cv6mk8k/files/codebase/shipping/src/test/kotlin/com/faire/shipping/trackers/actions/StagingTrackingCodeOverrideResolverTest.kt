package com.faire.shipping.trackers.actions

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ShipmentTrackingValidity
import com.faire.vendor.easypost.shipment_tracking.RealEasyPostShipmentTrackingApi.Companion.UNKNOWN_ERROR_CODE
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val TRACKING_CODE_WITHOUT_KEYWORD = "1234567890"
private const val TRACKING_CODE_WITH_VALID_KEYWORD = "abc-valid-123"
private const val TRACKING_CODE_WITH_UNKNOWN_KEYWORD = "123unknown456"
private const val TRACKING_CODE_WITH_INVALID_KEYWORD = "123invalid456"
private const val TRACKING_CODE_WITH_TRANSIENT_KEYWORD = "123transient456"
private const val TRACKING_CODE_WITH_NOT_FOUND_KEYWORD = "123not found456"
private const val TRACKING_CODE_WITH_OTHER_KEYWORD = "123other456"
private const val TRACKING_CODE_WITH_UPPERCASE_VALID_KEYWORD = "ABC-VALID-123"
private const val TRACKING_CODE_WITH_NOT_FOUND_AND_OTHER_KEYWORDS = "123not found other456"
private const val TRACKING_CODE_WITH_IN_TRANSIT_STATE = "PRO-IN_TRANSIT-123"
private const val TRACKING_CODE_WITH_NOT_FOUND_AND_DELIVERED_KEYWORDS = "PRO not found DELIVERED"
private const val TRACKER_NOT_FOUND_ERROR_CODE = "TRACKER.NOT_FOUND"
private const val TRACKER_INVALID_PARAMS_ERROR_CODE = "TRACKER.INVALID_PARAMS"

@TagProductArea(ProductArea.SHIPPING)
internal class StagingTrackingCodeOverrideResolverTest {
    private val resolver = StagingTrackingCodeOverrideResolver()

    @Test
    fun `resolve returns null when no keyword match`() {
        val result = resolver.resolve(
            trackingCode = TRACKING_CODE_WITHOUT_KEYWORD,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `resolve returns valid override`() {
        assertOverride(
            trackingCode = TRACKING_CODE_WITH_VALID_KEYWORD,
            expectedValidity = ShipmentTrackingValidity.VALID,
            expectedVendorErrorCode = null,
        )
    }

    @Test
    fun `resolve returns unknown override`() {
        assertOverride(
            trackingCode = TRACKING_CODE_WITH_UNKNOWN_KEYWORD,
            expectedValidity = ShipmentTrackingValidity.UNRECOGNIZED_CARRIER,
            expectedVendorErrorCode = null,
        )
    }

    @Test
    fun `resolve returns invalid override`() {
        assertOverride(
            trackingCode = TRACKING_CODE_WITH_INVALID_KEYWORD,
            expectedValidity = ShipmentTrackingValidity.INVALID_TRACKING_CODE,
            expectedVendorErrorCode = null,
        )
    }

    @Test
    fun `resolve returns transient override`() {
        assertOverride(
            trackingCode = TRACKING_CODE_WITH_TRANSIENT_KEYWORD,
            expectedValidity = ShipmentTrackingValidity.TRANSIENT_ERROR,
            expectedVendorErrorCode = UNKNOWN_ERROR_CODE,
        )
    }

    @Test
    fun `resolve returns not found override`() {
        assertOverride(
            trackingCode = TRACKING_CODE_WITH_NOT_FOUND_KEYWORD,
            expectedValidity = ShipmentTrackingValidity.OTHER_ERROR,
            expectedVendorErrorCode = TRACKER_NOT_FOUND_ERROR_CODE,
        )
    }

    @Test
    fun `resolve returns other override`() {
        assertOverride(
            trackingCode = TRACKING_CODE_WITH_OTHER_KEYWORD,
            expectedValidity = ShipmentTrackingValidity.OTHER_ERROR,
            expectedVendorErrorCode = TRACKER_INVALID_PARAMS_ERROR_CODE,
        )
    }

    @Test
    fun `resolve is case insensitive`() {
        assertOverride(
            trackingCode = TRACKING_CODE_WITH_UPPERCASE_VALID_KEYWORD,
            expectedValidity = ShipmentTrackingValidity.VALID,
            expectedVendorErrorCode = null,
        )
    }

    @Test
    fun `resolve returns valid for a tracker state keyword`() {
        assertOverride(
            trackingCode = TRACKING_CODE_WITH_IN_TRANSIT_STATE,
            expectedValidity = ShipmentTrackingValidity.VALID,
            expectedVendorErrorCode = null,
        )
    }

    @Test
    fun `resolve ignores tracker state keywords when they are not allowed`() {
        val result = resolver.resolve(
            trackingCode = TRACKING_CODE_WITH_IN_TRANSIT_STATE,
            allowTrackerStateKeywords = false,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `resolve keeps validity keywords when tracker state keywords are not allowed`() {
        val result = resolver.resolve(
            trackingCode = TRACKING_CODE_WITH_NOT_FOUND_AND_DELIVERED_KEYWORDS,
            allowTrackerStateKeywords = false,
        )

        assertThat(result?.validationResult).isEqualTo(ShipmentTrackingValidity.OTHER_ERROR)
    }

    @Test
    fun `resolve prioritizes validity keywords over tracker state keywords`() {
        assertOverride(
            trackingCode = TRACKING_CODE_WITH_NOT_FOUND_AND_DELIVERED_KEYWORDS,
            expectedValidity = ShipmentTrackingValidity.OTHER_ERROR,
            expectedVendorErrorCode = TRACKER_NOT_FOUND_ERROR_CODE,
        )
    }

    @Test
    fun `resolve prioritizes invalid over valid`() {
        assertOverride(
            trackingCode = TRACKING_CODE_WITH_INVALID_KEYWORD,
            expectedValidity = ShipmentTrackingValidity.INVALID_TRACKING_CODE,
            expectedVendorErrorCode = null,
        )
    }

    @Test
    fun `resolve prioritizes not found over other`() {
        assertOverride(
            trackingCode = TRACKING_CODE_WITH_NOT_FOUND_AND_OTHER_KEYWORDS,
            expectedValidity = ShipmentTrackingValidity.OTHER_ERROR,
            expectedVendorErrorCode = TRACKER_NOT_FOUND_ERROR_CODE,
        )
    }

    private fun assertOverride(
        trackingCode: String,
        expectedValidity: ShipmentTrackingValidity,
        expectedVendorErrorCode: String?,
    ) {
        val result = resolver.resolve(
            trackingCode = trackingCode,
        )

        assertThat(result).isNotNull()
        with(result!!) {
            assertThat(validationResult).isEqualTo(expectedValidity)
            assertThat(vendorErrorCode).isEqualTo(expectedVendorErrorCode)
        }
    }
}
