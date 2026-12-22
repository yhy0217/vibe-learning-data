package com.faire.vendor.easypost.shipment_tracking

import com.faire.core.env.Env
import com.faire.core.env.RealEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Shipment.TrackingStatus
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

private const val STATUS_KEYWORD_TRACKING_CODE = "INTRANSITCODE"
private const val PLAIN_TRACKING_CODE = "PRO12345600k"

@TagProductArea(ProductArea.SHIPPING)
internal class StagingTrackerStatusKeywordsTest {
    @ParameterizedTest
    @CsvSource(
        "PRO-PRE_TRANSIT-1, PRE_TRANSIT",
        "PRO-PRETRANSIT-1, PRE_TRANSIT",
        "PRO-IN_TRANSIT-1, IN_TRANSIT",
        "PROINTRANSIT1, IN_TRANSIT",
        "pro in transit 1, IN_TRANSIT",
        "PRO-OUT_FOR_DELIVERY-1, OUT_FOR_DELIVERY",
        "PRO-DELIVERED-1, DELIVERED",
        "PRO-AVAILABLE_FOR_PICKUP-1, AVAILABLE_FOR_PICKUP",
        "PRO-RETURN_TO_SENDER-1, RETURN_TO_SENDER",
        "PRO-FAILURE-1, FAILURE",
        "PRO-CANCELLED-1, CANCELLED",
    )
    fun `resolveStatus returns the status named in the tracking code`(trackingCode: String, expected: TrackingStatus) {
        assertThat(StagingTrackerStatusKeywords.resolveStatus(trackingCode)).isEqualTo(expected)
    }

    @Test
    fun `resolveStatus returns null without a status keyword`() {
        assertThat(StagingTrackerStatusKeywords.resolveStatus(PLAIN_TRACKING_CODE)).isNull()
    }

    @Test
    fun `resolveStatus prefers the earlier keyword when the tracking code names two statuses`() {
        assertThat(StagingTrackerStatusKeywords.resolveStatus("PRO-DELIVERED-OUT_FOR_DELIVERY"))
            .isEqualTo(TrackingStatus.OUT_FOR_DELIVERY)
    }

    @ParameterizedTest
    @ValueSource(strings = [Env.STAGING2, Env.PRERELEASE])
    fun `isStagingFakeTrackingCode is true for a status keyword on staging and prerelease`(envName: String) {
        assertThat(
            StagingTrackerStatusKeywords.isStagingFakeTrackingCode(env(envName), STATUS_KEYWORD_TRACKING_CODE),
        ).isTrue()
    }

    @ParameterizedTest
    @ValueSource(strings = [Env.PRODUCTION, Env.TOOLS, Env.TOOLS2, Env.DEVELOPMENT, Env.SANDBOX, Env.TEST])
    fun `isStagingFakeTrackingCode is false outside staging and prerelease`(envName: String) {
        assertThat(
            StagingTrackerStatusKeywords.isStagingFakeTrackingCode(env(envName), STATUS_KEYWORD_TRACKING_CODE),
        ).isFalse()
    }

    @Test
    fun `isStagingFakeTrackingCode is false without a status keyword`() {
        assertThat(
            StagingTrackerStatusKeywords.isStagingFakeTrackingCode(env(Env.STAGING2), PLAIN_TRACKING_CODE),
        ).isFalse()
    }

    @Test
    fun `isStagingFakeTrackingCode is false without a tracking code`() {
        assertThat(StagingTrackerStatusKeywords.isStagingFakeTrackingCode(env(Env.STAGING2), null)).isFalse()
        assertThat(StagingTrackerStatusKeywords.isStagingFakeTrackingCode(env(Env.STAGING2), " ")).isFalse()
    }

    private fun env(name: String): Env = RealEnv(name = name, infrastructureName = name)
}
