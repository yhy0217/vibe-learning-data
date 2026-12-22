package com.faire.catalogs.persistence.pricing_parity
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.MsrpEnforcementIssueScope
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private val CAPTURED_AT_CUTOFF = DateTime.parse("2026-09-18T17:45:00Z")
private val WINDOW_START = DateTime.parse("2026-09-01T16:30:00Z")
private val BEFORE_LOOKBACK = CAPTURED_AT_CUTOFF.minusDays(30)

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpEnforcementIssueScopeTest {

    @Test
    fun `includes a row captured at or after the cutoff whether or not it is stamped`() {
        val issueScope = MsrpEnforcementIssueScope(capturedAtCutoff = CAPTURED_AT_CUTOFF, openCycleWindowStart = null)

        assertThat(issueScope.includes(capturedAt = CAPTURED_AT_CUTOFF, readyForActionsAt = null)).isTrue()
        assertThat(issueScope.includes(capturedAt = CAPTURED_AT_CUTOFF, readyForActionsAt = WINDOW_START)).isTrue()
    }

    @Test
    fun `leaves out a row captured before the cutoff when there is no open cycle`() {
        val issueScope = MsrpEnforcementIssueScope(capturedAtCutoff = CAPTURED_AT_CUTOFF, openCycleWindowStart = null)

        assertThat(issueScope.includes(capturedAt = BEFORE_LOOKBACK, readyForActionsAt = WINDOW_START)).isFalse()
    }

    @Test
    fun `includes a row captured before the cutoff once it is stamped in the open cycle`() {
        val issueScope = MsrpEnforcementIssueScope(
            capturedAtCutoff = CAPTURED_AT_CUTOFF,
            openCycleWindowStart = WINDOW_START,
        )

        assertThat(issueScope.includes(capturedAt = BEFORE_LOOKBACK, readyForActionsAt = WINDOW_START)).isTrue()
        assertThat(issueScope.includes(capturedAt = BEFORE_LOOKBACK, readyForActionsAt = WINDOW_START.plusDays(3)))
            .isTrue()
    }

    @Test
    fun `leaves out a row captured before the cutoff that is unstamped or stamped before the open cycle`() {
        val issueScope = MsrpEnforcementIssueScope(
            capturedAtCutoff = CAPTURED_AT_CUTOFF,
            openCycleWindowStart = WINDOW_START,
        )

        assertThat(issueScope.includes(capturedAt = BEFORE_LOOKBACK, readyForActionsAt = null)).isFalse()
        assertThat(issueScope.includes(capturedAt = BEFORE_LOOKBACK, readyForActionsAt = WINDOW_START.minusSeconds(1)))
            .isFalse()
    }
}
