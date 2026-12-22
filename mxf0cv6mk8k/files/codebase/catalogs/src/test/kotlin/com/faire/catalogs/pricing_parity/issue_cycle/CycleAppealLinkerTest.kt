package com.faire.catalogs.pricing_parity.issue_cycle

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.AMAZON_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.OVERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandCycleAppeals
import com.faire.catalogs.pricing_parity.issue_cycle.service.CycleAppealKind
import com.faire.catalogs.pricing_parity.issue_cycle.service.CycleAppealLinker
import com.faire.catalogs.pricing_parity.issue_cycle.service.CycleAppealStatus
import com.faire.catalogs.pricing_parity.issue_cycle.service.CycleWindowSnapshot
import com.faire.catalogs.pricing_parity.issue_cycle.service.MsrpAppealSnapshot
import com.faire.catalogs.pricing_parity.issue_cycle.service.WspAppealSnapshot
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT_APPEAL
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT_APPEAL
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.pricing_parity.AppealDecision
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private val BRAND_TOKEN = Token.generate<BRAND>()
private val JAN_1 = DateTime.parse("2026-01-01T00:00:00Z")
private val FEB_1 = DateTime.parse("2026-02-01T00:00:00Z")
private val MAR_1 = DateTime.parse("2026-03-01T00:00:00Z")
private val APR_1 = DateTime.parse("2026-04-01T00:00:00Z")

@TagProductArea(ProductArea.PRICING_PARITY)
internal class CycleAppealLinkerTest {
    @Test
    fun `an MSRP appeal submitted while an MSRP enforcement cycle is open links to it`() {
        val openCycle = cycle(program = MSRP_ENFORCEMENT, windowStart = FEB_1)
        val decidedBy = Token.generate<USER>()
        val appeal = msrpAppeal(
            submittedAt = MAR_1,
            decision = CatalogMsrpAppealDecision.APPROVED,
            decidedAt = APR_1,
            decidedByUserToken = decidedBy,
            optionCount = 5,
            resolvedOptionCount = 4,
        )

        val row = link(
            cycles = listOf(openCycle),
            msrpAppeals = listOf(appeal),
            userNamesByToken = mapOf(decidedBy to "Ada Reviewer"),
        ).appeals.single()

        assertThat(row.kind).isEqualTo(CycleAppealKind.MSRP)
        assertThat(row.cycleToken).isEqualTo(openCycle.token)
        assertThat(row.status).isEqualTo(CycleAppealStatus.APPROVED)
        assertThat(row.decidedAt).isEqualTo(APR_1)
        assertThat(row.decidedByName).isEqualTo("Ada Reviewer")
        assertThat(row.itemCount).isEqualTo(5)
        assertThat(row.acceptedCount).isEqualTo(4)
    }

    @Test
    fun `an MSRP appeal submitted inside a closed window links to that cycle`() {
        val closedCycle = cycle(program = MSRP_ENFORCEMENT, windowStart = JAN_1, windowEnd = MAR_1)
        val appeal = msrpAppeal(submittedAt = FEB_1)

        val result = link(cycles = listOf(closedCycle), msrpAppeals = listOf(appeal))

        assertThat(result.appealsFor(closedCycle.token).map { it.appealToken }).containsExactly(appeal.token.id)
    }

    @Test
    fun `an MSRP appeal submitted exactly at the window end belongs to the closed cycle`() {
        val closedCycle = cycle(program = MSRP_ENFORCEMENT, windowStart = JAN_1, windowEnd = FEB_1)
        val appeal = msrpAppeal(submittedAt = FEB_1)

        val result = link(cycles = listOf(closedCycle), msrpAppeals = listOf(appeal))

        assertThat(result.appeals.single().cycleToken).isEqualTo(closedCycle.token)
    }

    @Test
    fun `an MSRP appeal submitted exactly at the window start belongs to the cycle`() {
        val closedCycle = cycle(program = MSRP_ENFORCEMENT, windowStart = JAN_1, windowEnd = FEB_1)
        val appeal = msrpAppeal(submittedAt = JAN_1)

        val result = link(cycles = listOf(closedCycle), msrpAppeals = listOf(appeal))

        assertThat(result.appeals.single().cycleToken).isEqualTo(closedCycle.token)
    }

    @Test
    fun `an MSRP appeal submitted after a closed window is unlinked`() {
        val closedCycle = cycle(program = MSRP_ENFORCEMENT, windowStart = JAN_1, windowEnd = FEB_1)
        val appeal = msrpAppeal(submittedAt = MAR_1)

        val result = link(cycles = listOf(closedCycle), msrpAppeals = listOf(appeal))

        assertThat(result.unlinkedAppeals.map { it.appealToken }).containsExactly(appeal.token.id)
    }

    @Test
    fun `an MSRP appeal while only Amazon or remediation cycles are open is unlinked`() {
        val amazonCycle = cycle(program = AMAZON_ENFORCEMENT, windowStart = JAN_1)
        val remediationCycle = cycle(program = OVERPRICE_REMEDIATION, windowStart = JAN_1)
        val appeal = msrpAppeal(submittedAt = FEB_1)

        val result = link(cycles = listOf(amazonCycle, remediationCycle), msrpAppeals = listOf(appeal))

        assertThat(result.unlinkedAppeals.map { it.appealToken }).containsExactly(appeal.token.id)
    }

    @Test
    fun `a WSP appeal links to the WSP cycle whose source audit is the appeal's audit`() {
        val auditToken = Token.generate<PRICING_VIOLATION_AUDIT>()
        val otherWspCycle = cycle(
            program = WSP_ENFORCEMENT,
            windowStart = JAN_1,
            windowEnd = FEB_1,
            sourceAuditToken = Token.generate<PRICING_VIOLATION_AUDIT>().id,
        )
        val matchingCycle = cycle(program = WSP_ENFORCEMENT, windowStart = MAR_1, sourceAuditToken = auditToken.id)
        val admin = Token.generate<USER>()
        val appeal = wspAppeal(
            auditToken = auditToken,
            decision = AppealDecision.APPROVED,
            decidedAt = APR_1,
            decidedByUserToken = admin,
            violationCount = 3,
        )

        val result = link(
            cycles = listOf(otherWspCycle, matchingCycle),
            wspAppeals = listOf(appeal),
            userNamesByToken = mapOf(admin to "Wes Admin"),
        )

        val row = result.appeals.single()
        assertThat(row.kind).isEqualTo(CycleAppealKind.WSP)
        assertThat(row.cycleToken).isEqualTo(matchingCycle.token)
        assertThat(row.status).isEqualTo(CycleAppealStatus.APPROVED)
        assertThat(row.decidedAt).isEqualTo(APR_1)
        assertThat(row.decidedByName).isEqualTo("Wes Admin")
        assertThat(row.itemCount).isEqualTo(3)
        assertThat(row.acceptedCount).isNull()
    }

    @Test
    fun `appeals from before any cycle are unlinked`() {
        val msrpCycle = cycle(program = MSRP_ENFORCEMENT, windowStart = MAR_1)
        val msrpAppealBeforeCycle = msrpAppeal(submittedAt = JAN_1)
        val wspAppealWithoutCycle = wspAppeal(auditToken = Token.generate<PRICING_VIOLATION_AUDIT>())

        val result = link(
            cycles = listOf(msrpCycle),
            msrpAppeals = listOf(msrpAppealBeforeCycle),
            wspAppeals = listOf(wspAppealWithoutCycle),
        )

        assertThat(result.unlinkedAppeals.map { it.appealToken }).containsExactlyInAnyOrder(
            msrpAppealBeforeCycle.token.id,
            wspAppealWithoutCycle.token.id,
        )
        assertThat(result.appealsFor(msrpCycle.token)).isEmpty()
    }

    @Test
    fun `an appeal matching several cycles links to the one with the latest window start`() {
        val earlierCycle = cycle(program = MSRP_ENFORCEMENT, windowStart = JAN_1)
        val latestCycle = cycle(program = MSRP_ENFORCEMENT, windowStart = MAR_1)
        val middleCycle = cycle(program = MSRP_ENFORCEMENT, windowStart = FEB_1)
        val appeal = msrpAppeal(submittedAt = APR_1)

        val result = link(cycles = listOf(earlierCycle, latestCycle, middleCycle), msrpAppeals = listOf(appeal))

        assertThat(result.appeals.single().cycleToken).isEqualTo(latestCycle.token)
    }

    @Test
    fun `a WSP appeal whose audit sources several cycles links to the one with the latest window start`() {
        val auditToken = Token.generate<PRICING_VIOLATION_AUDIT>()
        val earlierCycle = cycle(
            program = WSP_ENFORCEMENT,
            windowStart = JAN_1,
            windowEnd = FEB_1,
            sourceAuditToken = auditToken.id,
        )
        val latestCycle = cycle(program = WSP_ENFORCEMENT, windowStart = MAR_1, sourceAuditToken = auditToken.id)
        val middleCycle = cycle(
            program = WSP_ENFORCEMENT,
            windowStart = FEB_1,
            windowEnd = MAR_1,
            sourceAuditToken = auditToken.id,
        )
        val appeal = wspAppeal(auditToken = auditToken)

        val result = link(cycles = listOf(earlierCycle, latestCycle, middleCycle), wspAppeals = listOf(appeal))

        assertThat(result.appeals.single().cycleToken).isEqualTo(latestCycle.token)
    }

    @Test
    fun `a pending MSRP appeal reports its status as pending`() {
        val appeal = msrpAppeal(decision = null)

        val row = link(msrpAppeals = listOf(appeal)).appeals.single()

        assertThat(row.status).isEqualTo(CycleAppealStatus.PENDING)
        assertThat(row.decidedAt).isNull()
        assertThat(row.decidedByName).isNull()
    }

    @Test
    fun `the decider name is null for a pending appeal and for a decider with no user row`() {
        val admin = Token.generate<USER>()
        val pendingWithAdmin = wspAppeal(decidedByUserToken = admin)
        val decidedByUnknownUser = msrpAppeal(
            decision = CatalogMsrpAppealDecision.REJECTED,
            decidedAt = MAR_1,
            decidedByUserToken = Token.generate<USER>(),
        )

        val result = link(
            msrpAppeals = listOf(decidedByUnknownUser),
            wspAppeals = listOf(pendingWithAdmin),
            userNamesByToken = mapOf(admin to "Wes Admin"),
        )

        assertThat(result.appeals.map { it.decidedByName }).containsOnlyNulls()
    }

    @Test
    fun `appeals are ordered newest first`() {
        val older = msrpAppeal(submittedAt = JAN_1)
        val newer = wspAppeal(submittedAt = MAR_1)
        val middle = msrpAppeal(submittedAt = FEB_1)

        val result = link(msrpAppeals = listOf(older, middle), wspAppeals = listOf(newer))

        assertThat(result.appeals.map { it.appealToken })
            .containsExactly(newer.token.id, middle.token.id, older.token.id)
    }

    private fun link(
        cycles: List<CycleWindowSnapshot> = listOf(),
        msrpAppeals: List<MsrpAppealSnapshot> = listOf(),
        wspAppeals: List<WspAppealSnapshot> = listOf(),
        userNamesByToken: Map<Token<USER>, String?> = mapOf(),
    ): BrandCycleAppeals = CycleAppealLinker.link(
        brandToken = BRAND_TOKEN,
        cycles = cycles,
        msrpAppeals = msrpAppeals,
        wspAppeals = wspAppeals,
        userNamesByToken = userNamesByToken,
    )

    private fun cycle(
        program: PricingProgram,
        windowStart: DateTime,
        windowEnd: DateTime? = null,
        sourceAuditToken: String? = null,
    ): CycleWindowSnapshot = CycleWindowSnapshot(
        token = Token.generate<BRAND_PRICING_ISSUE_CYCLE>(),
        program = program,
        windowStart = windowStart,
        windowEnd = windowEnd,
        sourceAuditToken = sourceAuditToken,
    )

    private fun msrpAppeal(
        submittedAt: DateTime = FEB_1,
        decision: CatalogMsrpAppealDecision? = null,
        decidedAt: DateTime? = null,
        decidedByUserToken: Token<USER>? = null,
        optionCount: Int = 1,
        resolvedOptionCount: Int = 0,
    ): MsrpAppealSnapshot = MsrpAppealSnapshot(
        token = Token.generate<MSRP_REVIEW_AUDIT_APPEAL>(),
        submittedAt = submittedAt,
        decision = decision,
        decidedAt = decidedAt,
        decidedByUserToken = decidedByUserToken,
        optionCount = optionCount,
        resolvedOptionCount = resolvedOptionCount,
    )

    private fun wspAppeal(
        auditToken: Token<PRICING_VIOLATION_AUDIT> = Token.generate<PRICING_VIOLATION_AUDIT>(),
        submittedAt: DateTime = FEB_1,
        decision: AppealDecision? = null,
        decidedAt: DateTime? = null,
        decidedByUserToken: Token<USER>? = null,
        violationCount: Int = 0,
    ): WspAppealSnapshot = WspAppealSnapshot(
        token = Token.generate<PRICING_VIOLATION_AUDIT_APPEAL>(),
        auditToken = auditToken,
        decision = decision,
        submittedAt = submittedAt,
        decidedAt = decidedAt,
        decidedByUserToken = decidedByUserToken,
        violationCount = violationCount,
    )
}
