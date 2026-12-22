package com.faire.shipping.client

import com.faire.proto.data.Shipment

/**
 * Test tracking fixtures for the *orders* service.
 *
 * These fixtures provide standardized behavior for tests running against the shipping service
 * fake RPCs.
 *
 * **Note:** This knowingly duplicates data from `FakeEasypostServiceApi`. Unfortunately, since
 * that API is used in tests and deployed to prerelease, it cannot live in the `/testFixtures`
 * source set. Therefore, these fixtures cannot be used by the fake API unless they are also
 * placed in the `main` source set—which is a bad pattern and should be avoided.
 *
 * Further, clients of the shipping service should not know about EasyPost-specific things at all,
 * so this kind of clean boundary is what we want long-term anyway. To support orders tests which
 * drove shipment state through tinkering with `FakeEasypostServiceApi` directly, these codes are
 * the fake EasyPost ones.
 */
object TestShippingTrackingFixtures {
    const val DEFAULT_TRACKING_URL = "https://tracking.test/"
    const val FAKE_SHIPPING_LABEL_URL = "https://shipping.test/labels/sample.pdf"

    const val EASYPOST_DEFAULT_TRACKING_URL = "https://track.easypost.com/"
    const val EASYPOST_DELIVERED_TRACKING_URL =
        "https://track.easypost.com/djE6dHJrXzE4NjE1Zjc3NjhmZTQyM2I5ZTA1NTliNTdkODljYWU3"
    const val EASYPOST_UNKNOWN_OR_PRE_TRANSIT_TRACKING_URL =
        "https://track.easypost.com/djE6dHJrX2Y5ODZiNDg3NmM0ZjRmNjU5MmIwZDk4Y2JiNmEwYzc0"
    const val EASYPOST_IN_TRANSIT_TRACKING_URL =
        "https://track.easypost.com/djE6dHJrX2I4NjM5ZDFlZGI5YTQ2MTk5MDZkODI4M2E0NzA1ZjMy"
    const val EASYPOST_RETURN_TO_SENDER_TRACKING_URL =
        "https://track.easypost.com/djE6dHJrX2MwM2RkMmEzZWFjNDQ5NjU4OWY3M2QwZDA2NWNjMDI4"
    const val EASYPOST_FAILURE_TRACKING_URL =
        "https://track.easypost.com/djE6dHJrX2I1ODZiZjVkOGQ2NDRjYWI4NjAzMDhiMTFlNTlkMTBi"

    const val FAKE_TRACKING_CODE_UNKNOWN = "CJ123456789US"
    const val FAKE_TRACKING_CODE_PRE_TRANSIT = "EZ1000000001"
    const val FAKE_TRACKING_CODE_ERROR = "this is not a tracking code"
    const val FAKE_TRACKING_CODE_IN_TRANSIT = "CJ888888888US"
    const val FAKE_TRACKING_CODE_IN_TRANSIT_ETA_EPOCH = "CJ999999999US"
    const val ANOTHER_FAKE_TRACKING_CODE_IN_TRANSIT = "CJ777777777US"
    const val FAKE_TRACKING_CODE_IN_TRANSIT_AT_CURRENT_TIME = "CJ000000000US"
    const val FAKE_TRACKING_CODE_IN_TRANSIT_2_DAYS_AFTER_CURRENT_TIME = "CJ000000001US"
    const val FAKE_TRACKING_CODE_RETURN = "1ZY19E537291339626"
    const val FAKE_TRACKING_CODE_FAILURE = "1ZY19E537292562641"
    const val FAKE_TRACKING_CODE_DELIVERED = "LM984812093US"
    const val FAKE_UPS_TRACKING_CODE = "1ZY19E534321339688"
    const val FAKE_ROYAL_MAIL_TRACKING_CODE = "GB123456789"
    const val FAKE_DPD_TRACKING_CODE = "1234567890"
    const val FAKE_FULL_DPD_TRACKING_CODE = "15971234567890"

    val FAKE_TRACKING_CODES: List<String> = listOf(
        FAKE_TRACKING_CODE_UNKNOWN,
        FAKE_TRACKING_CODE_IN_TRANSIT,
        FAKE_TRACKING_CODE_IN_TRANSIT_ETA_EPOCH,
        ANOTHER_FAKE_TRACKING_CODE_IN_TRANSIT,
        FAKE_TRACKING_CODE_IN_TRANSIT_AT_CURRENT_TIME,
        FAKE_TRACKING_CODE_IN_TRANSIT_2_DAYS_AFTER_CURRENT_TIME,
        FAKE_TRACKING_CODE_RETURN,
        FAKE_TRACKING_CODE_FAILURE,
        FAKE_TRACKING_CODE_DELIVERED,
        FAKE_UPS_TRACKING_CODE,
        FAKE_ROYAL_MAIL_TRACKING_CODE,
    )

    val TEST_TRACKING_CODES: List<String> = listOf(
        FAKE_TRACKING_CODE_PRE_TRANSIT,
        "EZ2000000002",
        "EZ3000000003",
        "EZ4000000004",
        "EZ5000000005",
        "EZ6000000006",
        "EZ7000000007",
    )

    fun isTestTrackingCode(trackingCode: String): Boolean =
        trackingCode in TEST_TRACKING_CODES

    fun testTrackingCodes(trackingCodes: List<String>): List<String> =
        trackingCodes.filter(::isTestTrackingCode)

    fun trackingStatusFor(trackingCode: String): Shipment.TrackingStatus =
        trackedStatusesFor(trackingCode).last()

    fun trackedStatusesFor(trackingCode: String): Set<Shipment.TrackingStatus> = when (trackingCode) {
        FAKE_TRACKING_CODE_UNKNOWN -> linkedSetOf(Shipment.TrackingStatus.UNKNOWN)
        FAKE_TRACKING_CODE_PRE_TRANSIT -> linkedSetOf(
            Shipment.TrackingStatus.UNKNOWN,
            Shipment.TrackingStatus.PRE_TRANSIT,
        )
        FAKE_TRACKING_CODE_ERROR -> linkedSetOf(
            Shipment.TrackingStatus.UNKNOWN,
            Shipment.TrackingStatus.ERROR,
        )
        FAKE_TRACKING_CODE_RETURN -> terminalStatuses(Shipment.TrackingStatus.RETURN_TO_SENDER)
        FAKE_TRACKING_CODE_FAILURE -> terminalStatuses(Shipment.TrackingStatus.FAILURE)
        FAKE_TRACKING_CODE_DELIVERED -> terminalStatuses(Shipment.TrackingStatus.DELIVERED)
        else -> linkedSetOf(
            Shipment.TrackingStatus.UNKNOWN,
            Shipment.TrackingStatus.PRE_TRANSIT,
            Shipment.TrackingStatus.IN_TRANSIT,
        )
    }

    fun publicTrackingUrlFor(trackingCode: String): String = when (trackingCode) {
        FAKE_TRACKING_CODE_DELIVERED -> EASYPOST_DELIVERED_TRACKING_URL
        FAKE_TRACKING_CODE_UNKNOWN,
        FAKE_TRACKING_CODE_PRE_TRANSIT,
        -> EASYPOST_UNKNOWN_OR_PRE_TRANSIT_TRACKING_URL
        FAKE_TRACKING_CODE_IN_TRANSIT_ETA_EPOCH,
        ANOTHER_FAKE_TRACKING_CODE_IN_TRANSIT,
        FAKE_TRACKING_CODE_IN_TRANSIT,
        -> EASYPOST_IN_TRANSIT_TRACKING_URL
        FAKE_TRACKING_CODE_RETURN -> EASYPOST_RETURN_TO_SENDER_TRACKING_URL
        FAKE_TRACKING_CODE_FAILURE -> EASYPOST_FAILURE_TRACKING_URL
        else -> EASYPOST_DEFAULT_TRACKING_URL
    }

    private fun terminalStatuses(terminalStatus: Shipment.TrackingStatus): Set<Shipment.TrackingStatus> =
        linkedSetOf(
            Shipment.TrackingStatus.UNKNOWN,
            Shipment.TrackingStatus.PRE_TRANSIT,
            Shipment.TrackingStatus.IN_TRANSIT,
            Shipment.TrackingStatus.OUT_FOR_DELIVERY,
            terminalStatus,
        )
}
