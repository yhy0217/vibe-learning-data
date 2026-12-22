package com.faire.catalogs.pricing_parity.enforcement
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpAppealDecisionEmailResolver
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpAppealDecisionEmailResolver.AppealPriceRow
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpAppealDecisionEmailResolver.DecidedAppeal
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpAppealDecisionEmailResolverTest {

    private val deadline = DateTime(2026, 5, 15, 0, 0, 0, DateTimeZone.UTC)
    private val submittedAfterDeadline = DateTime(2026, 5, 20, 0, 0, 0, DateTimeZone.UTC)
    private val submittedBeforeDeadline = DateTime(2026, 5, 10, 0, 0, 0, DateTimeZone.UTC)

    @Test
    fun `restorationExpected is true when an approved appeal was downranked during review`() {
        val appeals = listOf(
            approvedAppeal(submittedAfterDeadline, listOf(egregiousRow(deadline = deadline))),
        )

        assertThat(MsrpAppealDecisionEmailResolver.restorationExpected(appeals)).isTrue()
    }

    @Test
    fun `restorationExpected is false when the appeal was submitted before the deadline`() {
        val appeals = listOf(
            approvedAppeal(submittedBeforeDeadline, listOf(egregiousRow(deadline = deadline))),
        )

        assertThat(MsrpAppealDecisionEmailResolver.restorationExpected(appeals)).isFalse()
    }

    @Test
    fun `restorationExpected is false when the row has no deadline`() {
        val appeals = listOf(
            approvedAppeal(submittedAfterDeadline, listOf(egregiousRow(deadline = null))),
        )

        assertThat(MsrpAppealDecisionEmailResolver.restorationExpected(appeals)).isFalse()
    }

    @Test
    fun `restorationExpected is false for non-egregious rows`() {
        val appeals = listOf(
            approvedAppeal(
                submittedAfterDeadline,
                listOf(egregiousRow(deadline = deadline).copy(isEgregious = false)),
            ),
        )

        assertThat(MsrpAppealDecisionEmailResolver.restorationExpected(appeals)).isFalse()
    }

    @Test
    fun `restorationExpected only considers approved appeals`() {
        val appeals = listOf(
            DecidedAppeal(
                decision = CatalogMsrpAppealDecision.REJECTED,
                submittedAt = submittedAfterDeadline,
                priceRows = listOf(egregiousRow(deadline = deadline)),
            ),
        )

        assertThat(MsrpAppealDecisionEmailResolver.restorationExpected(appeals)).isFalse()
    }

    private fun approvedAppeal(submittedAt: DateTime, rows: List<AppealPriceRow>): DecidedAppeal =
        DecidedAppeal(CatalogMsrpAppealDecision.APPROVED, submittedAt, rows)

    private fun egregiousRow(deadline: DateTime?): AppealPriceRow = AppealPriceRow(
        isEgregious = true,
        deadline = deadline,
    )
}
