package com.faire.catalogs.pricing_parity.brand_appeals

import com.faire.catalogs.pricing_parity.brand_appeals.service.AppealExpectedDecisionDateResolver
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

@TagProductArea(ProductArea.PRICING_PARITY)
internal class AppealExpectedDecisionDateResolverTest {

    @ParameterizedTest(name = "submitted {0} is expected by {1}")
    @CsvSource(
        "2026-12-07T10:15:00Z, 2026-12-10T10:15:00Z",
        "2026-12-09T10:15:00Z, 2026-12-14T10:15:00Z",
        "2026-12-11T23:59:00Z, 2026-12-16T23:59:00Z",
        "2026-12-12T10:15:00Z, 2026-12-16T10:15:00Z",
        "2026-12-13T10:15:00Z, 2026-12-16T10:15:00Z",
    )
    fun `adds three business days to the submission, skipping weekends`(submittedAt: String, expected: String) {
        val expectedDecisionAt = AppealExpectedDecisionDateResolver.expectedDecisionAt(utc(submittedAt))

        assertThat(expectedDecisionAt).isEqualTo(utc(expected))
    }

    @Test
    fun `skips weekends in UTC whatever zone the submission time carries`() {
        val fridayEveningInToronto = DateTime.parse("2026-12-11T22:00:00-05:00")
            .withZone(DateTimeZone.forID("America/Toronto"))

        val expectedDecisionAt = AppealExpectedDecisionDateResolver.expectedDecisionAt(fridayEveningInToronto)

        assertThat(expectedDecisionAt).isEqualTo(utc("2026-12-16T03:00:00Z"))
    }

    private fun utc(isoDateTime: String): DateTime = DateTime.parse(isoDateTime).withZone(DateTimeZone.UTC)
}
