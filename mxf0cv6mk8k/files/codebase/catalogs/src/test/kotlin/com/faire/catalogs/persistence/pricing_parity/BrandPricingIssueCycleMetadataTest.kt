package com.faire.catalogs.persistence.pricing_parity

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleMetadata
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.google.gson.Gson
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private val LAST_SCANNED_AT = DateTime.parse("2026-04-01T12:00:00Z")
private val FIRST_CAPTURE_AT = DateTime.parse("2026-03-01T12:00:00Z")
private val LAST_CLOSED_WINDOW_END = DateTime.parse("2026-03-15T12:00:00Z")

@TagProductArea(ProductArea.PRICING_PARITY)
internal class BrandPricingIssueCycleMetadataTest {
    @Test
    fun `open cycle uses the earlier of firstCaptureAt and lastScannedAt`() {
        val metadata = BrandPricingIssueCycleMetadata(lastScannedAt = LAST_SCANNED_AT)

        assertThat(
            metadata.capturedAtOnOrAfter(
                openFirstCaptureAt = FIRST_CAPTURE_AT,
                lastClosedWindowEnd = LAST_CLOSED_WINDOW_END,
            ),
        ).isEqualTo(FIRST_CAPTURE_AT)
        assertThat(
            BrandPricingIssueCycleMetadata(lastScannedAt = FIRST_CAPTURE_AT.minusDays(1)).capturedAtOnOrAfter(
                openFirstCaptureAt = FIRST_CAPTURE_AT,
                lastClosedWindowEnd = LAST_CLOSED_WINDOW_END,
            ),
        ).isEqualTo(FIRST_CAPTURE_AT.minusDays(1))
    }

    @Test
    fun `closed cycle prefers lastScannedAt over windowEnd`() {
        val metadata = BrandPricingIssueCycleMetadata(lastScannedAt = LAST_SCANNED_AT)

        assertThat(
            metadata.capturedAtOnOrAfter(
                openFirstCaptureAt = null,
                lastClosedWindowEnd = LAST_CLOSED_WINDOW_END,
            ),
        ).isEqualTo(LAST_SCANNED_AT)
    }

    @Test
    fun `missing lastScannedAt falls back to the cycle window bound`() {
        val metadata = BrandPricingIssueCycleMetadata()

        assertThat(
            metadata.capturedAtOnOrAfter(
                openFirstCaptureAt = FIRST_CAPTURE_AT,
                lastClosedWindowEnd = LAST_CLOSED_WINDOW_END,
            ),
        ).isEqualTo(FIRST_CAPTURE_AT)
        assertThat(
            metadata.capturedAtOnOrAfter(
                openFirstCaptureAt = null,
                lastClosedWindowEnd = LAST_CLOSED_WINDOW_END,
            ),
        ).isEqualTo(LAST_CLOSED_WINDOW_END)
        assertThat(
            metadata.capturedAtOnOrAfter(
                openFirstCaptureAt = null,
                lastClosedWindowEnd = null,
            ),
        ).isNull()
    }

    @Test
    fun `JSON without cooldownBlockExpiresAt deserializes with a null field`() {
        val restored = Gson().fromJson(
            """{"lastScannedAt":null,"audit":{},"msrpViolationBatchRunsByDagId":{}}""",
            BrandPricingIssueCycleMetadata::class.java,
        )

        with(restored) {
            assertThat(lastScannedAt).isNull()
            assertThat(audit).isEmpty()
            assertThat(msrpViolationBatchRunsByDagId).isEmpty()
            assertThat(cooldownBlockExpiresAt).isNull()
        }
    }
}
